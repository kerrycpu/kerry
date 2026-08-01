package com.example.demo.ilink;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.config.ILinkConfig;
import com.github.wechat.ilink.sdk.core.context.ResumeContext;
import com.github.wechat.ilink.sdk.core.exception.SessionExpiredException;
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
 * iLink SDK 封装层：构建客户端、管理登录二维码、接收消息回调、断线重连。
 *
 * <p>扫码登录成功后会话持久化到磁盘，在 {@code ilink.session.ttl}（默认 24 小时）内重启免扫码。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IlinkService {

    private final MessageProcessingService messageProcessingService;
    private final IlinkSessionStore sessionStore;

    @Value("${ilink.read-timeout:PT45S}")
    private Duration readTimeout;
    @Value("${ilink.poll-interval:PT1S}")
    private Duration pollInterval;

    private ILinkClient client;
    /** 当前二维码内容，供网页展示；已登录恢复时为 {@code null} */
    private volatile String qrCodeContent;

    @EventListener(ApplicationReadyEvent.class)
    public void autoInit() {
        buildClient();
        if (client.isLoggedIn()) {
            persistSession();
            log.info("已从持久化会话恢复登录（{} 小时内有效），无需扫码", sessionStore.getSessionTtl().toHours());
            return;
        }
        qrCodeContent = client.executeLogin();
        log.info("二维码已生成，访问 http://localhost:8080/qr 扫码登录");
    }

    public String testConnection() {
        buildClient();
        if (client.isLoggedIn()) {
            LoginContext context = client.getLoginContext();
            return String.format("联通测试成功！\nBotId: %s\n（已从持久化会话恢复）", context.getBotId());
        }
        if (qrCodeContent == null || qrCodeContent.isBlank()) {
            qrCodeContent = client.executeLogin();
        }
        return waitForLogin();
    }

    public String getQrCodeContent() {
        return qrCodeContent;
    }

    public boolean isLoggedIn() {
        return client != null && client.isLoggedIn();
    }

    /** 获取全局 ILinkClient，供定时任务等后台场景复用 */
    public ILinkClient getClient() {
        return client;
    }

    private void buildClient() {
        if (client != null) {
            return;
        }

        ILinkConfig config = ILinkConfig.builder()
                .readTimeoutMs(readTimeout.toMillis())
                .heartbeatIntervalMs(pollInterval.toMillis())
                .build();

        var builder = ILinkClient.builder()
                .config(config)
                .onLogin(new OnLoginListener() {
                    @Override
                    public void onLoginSuccess(LoginContext context) {
                        log.info("登录成功，botId = {}", context.getBotId());
                        qrCodeContent = null;
                        persistSession();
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
                        persistSession();
                    }

                    @Override
                    public void onReconnectFailed(Throwable throwable) {
                        log.error("iLink 重连失败: {}",
                                throwable != null ? throwable.getMessage() : "未知原因");
                        if (isSessionExpired(throwable)) {
                            restartLogin("服务端会话过期");
                        }
                    }
                })
                .onMessage(new OnMessageListener() {
                    @Override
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
                        persistSession();
                    }
                });

        sessionStore.loadResumeContext().ifPresent(builder::resumeContext);
        client = builder.build();
        log.info("iLink 客户端构建完成，loggedIn={}", client.isLoggedIn());
    }

    private synchronized void restartLogin(String reason) {
        log.warn("iLink {}，清除持久化会话并重新生成二维码", reason);
        sessionStore.clear();
        qrCodeContent = null;
        if (client != null) {
            client.close();
            client = null;
        }
        buildClient();
        if (!client.isLoggedIn()) {
            qrCodeContent = client.executeLogin();
            log.info("新二维码已生成，访问 http://localhost:8080/qr 重新扫码");
        }
    }

    private void persistSession() {
        if (client == null || !client.isLoggedIn()) {
            return;
        }
        try {
            ResumeContext resumeContext = client.exportResumeContext();
            sessionStore.save(resumeContext);
        } catch (Exception e) {
            log.warn("持久化 iLink 会话失败: {}", e.getMessage());
        }
    }

    private static boolean isSessionExpired(Throwable throwable) {
        while (throwable != null) {
            if (throwable instanceof SessionExpiredException) {
                return true;
            }
            throwable = throwable.getCause();
        }
        return false;
    }

    private String waitForLogin() {
        try {
            LoginContext context = client.getLoginFuture().get(60, TimeUnit.SECONDS);
            log.info("登录完成，botId = {}", context.getBotId());
            persistSession();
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

    @PreDestroy
    public void destroy() {
        if (client != null) {
            persistSession();
            log.info("关闭 iLink 客户端");
            client.close();
        }
    }
}
