package com.example.demo.ilink;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.listener.OnDisconnectListener;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * iLink 客户端生命周期管理：启动时自动初始化、生成登录二维码，并注册消息回调。
 *
 * <p>收到微信消息后委托 {@link MessageProcessingService} 异步处理；连接断开时由 SDK 自动重连。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
/**
 * iLink SDK 封装层：构建客户端、管理登录二维码、接收消息回调、断线重连。
 * 消息到达后提交给 MessageProcessingService 异步处理，自己立刻返回接下一波。
 */
public class IlinkService {

    private final MessageProcessingService messageProcessingService;
    @Value("${ilink.read-timeout:PT45S}")
    private Duration readTimeout;
    @Value("${ilink.poll-interval:PT1S}")
    private Duration pollInterval;
    private ILinkClient client;
    /** 当前二维码内容，供网页展示 */
    private volatile String qrCodeContent;

    // ==================== 自动初始化（项目启动时） ====================

    /**
     * 应用就绪后自动构建 iLink 客户端并生成登录二维码。
     *
     * <p>不阻塞等待扫码，二维码可通过 {@link #getQrCodeContent()} 或 {@code /qr} 页面查看。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void autoInit() {
        buildClient();
        String qr = client.executeLogin();
        this.qrCodeContent = qr;
        log.info("二维码已生成，访问 http://localhost:8080/qr 扫码登录");
    }

    // ==================== CLI testilink 命令 ====================

    /**
     * 手动触发 iLink 联通测试（CLI {@code testilink} 命令入口）。
     *
     * <p>若客户端尚未初始化则先构建并生成二维码，随后阻塞等待扫码登录结果。</p>
     *
     * @return 登录成功、超时或失败时的可读提示文本
     */
    public String testConnection() {
        if (client == null) {
            buildClient();
            String qr = client.executeLogin();
            this.qrCodeContent = qr;
        }
        return waitForLogin();
    }

    // ==================== 二维码展示 ====================

    /**
     * 获取当前 iLink 登录二维码的原始内容。
     *
     * @return 二维码字符串；尚未生成时为 {@code null}
     */
    public String getQrCodeContent() {
        return qrCodeContent;
    }

    // ==================== 内部方法 ====================

    /** 构建 iLink 客户端，注册回调 */
    private void buildClient() {
        if (client != null) return;

        ILinkConfig config = ILinkConfig.builder()
                // 服务端长轮询窗口约 35 秒，客户端必须留出网络传输余量。
                .readTimeoutMs(readTimeout.toMillis())
                // SDK 2.3.3 通过心跳任务拉取消息，默认 30 秒会造成明显批量延迟。
                .heartbeatIntervalMs(pollInterval.toMillis())
                .build();

        client = ILinkClient.builder()
                .config(config)
                .onLogin(new OnLoginListener() {
                    @Override
                    public void onLoginSuccess(LoginContext context) {
                        log.info("登录成功，botId = {}", context.getBotId());
                    }

                    @Override
                    public void onLoginFailure(Throwable throwable) {
                        log.error("登录失败: {}", throwable.getMessage());
                    }
                })
                .onDisconnect(new OnDisconnectListener() {
                    @Override
                    public void onDisconnect(Throwable throwable) {
                        log.warn("iLink 连接断开: {}",
                                throwable != null ? throwable.getMessage() : "未知原因");
                    }

                    @Override
                    public void onReconnectStart(int attempt) {
                        log.warn("iLink 开始第 {} 次重连", attempt);
                    }

                    @Override
                    public void onReconnectSuccess() {
                        log.info("iLink 重连成功");
                    }

                    @Override
                    public void onReconnectFailed(Throwable throwable) {
                        log.error("iLink 重连失败: {}",
                                throwable != null ? throwable.getMessage() : "未知原因");
                    }
                })
                .onMessage(new OnMessageListener() {
                    @Override
                    /* 见类注释 */
    public void onMessages(List<WeixinMessage> messages) {
                        for (WeixinMessage msg : messages) {
                            if (!messageProcessingService.submit(msg, client)) {
                                try {
                                    client.sendText(
                                            msg.getFrom_user_id(),
                                            "系统当前繁忙，请稍后重试");
                                } catch (IOException e) {
                                    log.error("发送繁忙提示失败: {}", e.getMessage(), e);
                                }
                            }
                        }
                    }
                })
                .build();
        log.info("iLink 客户端构建完成");
    }

    /** 阻塞等待登录结果 */
    private String waitForLogin() {
        try {
            LoginContext context = client.getLoginFuture().get(60, TimeUnit.SECONDS);
            log.info("登录完成，botId = {}", context.getBotId());
            return String.format("联通测试成功！\nBotId: %s", context.getBotId());
        } catch (TimeoutException e) {
            return "联通测试超时：未在 60 秒内扫码登录";
        } catch (ExecutionException e) {
            String reason = e.getCause() != null ? e.getCause().getMessage() : "未知原因";
            return "登录失败: " + reason;
        } catch (Exception e) {
            return "联通测试失败: " + e.getMessage();
        }
    }

    /**
     * 应用关闭时释放 iLink 客户端资源。
     */
    @PreDestroy
    public void destroy() {
        if (client != null) {
            log.info("关闭 iLink 客户端");
            client.close();
        }
    }

}
