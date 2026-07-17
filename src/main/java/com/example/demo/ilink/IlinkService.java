package com.example.demo.ilink;

import com.example.demo.agent.AgentDispatcher;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.listener.OnLoginListener;
import com.github.wechat.ilink.sdk.core.listener.OnMessageListener;
import com.github.wechat.ilink.sdk.core.login.LoginContext;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Service
@RequiredArgsConstructor
public class IlinkService {

    private final AgentDispatcher agentDispatcher;
    private ILinkClient client;

    public String testConnection() {
        if (client != null) {
            return "ilink 已启动，请勿重复测试";
        }

        try {
            log.info("开始 ilink 联通测试...");

            client = ILinkClient.builder()
                    .onLogin(new OnLoginListener() {
                        @Override
                        public void onLoginSuccess(LoginContext context) {
                            log.info("登录成功，botId = {}", context.getBotId());
                            System.out.println("登录成功！BotId: " + context.getBotId());
                        }

                        @Override
                        public void onLoginFailure(Throwable throwable) {
                            log.error("登录失败: {}", throwable.getMessage());
                            System.out.println("登录失败: " + throwable.getMessage());
                        }
                    })
                    .onMessage(new OnMessageListener() {
                        @Override
                        public void onMessages(List<WeixinMessage> messages) {
                            for (WeixinMessage msg : messages) {
                                try {
                                    agentDispatcher.dispatch(msg, client);
                                } catch (IOException e) {
                                    throw new RuntimeException(e);
                                }
                            }
                        }
                    })
                    .build();
            log.info("ilink 客户端构建成功");

            String qrCodeContent = client.executeLogin();
            log.info("获取二维码成功");
            System.out.println("========== 请将以下内容渲染为二维码后扫码登录 ==========");
            System.out.println(qrCodeContent);
            System.out.println("======================================================");

            LoginContext context = client.getLoginFuture().get(60, TimeUnit.SECONDS);
            log.info("联通测试完成，botId = {}", context.getBotId());

            return String.format("联通测试成功！\nBotId: %s", context.getBotId());

        } catch (TimeoutException e) {
            log.warn("联通测试超时：等待扫码超过 60 秒");
            return "联通测试超时：未在 60 秒内扫码登录";
        } catch (ExecutionException e) {
            String reason = e.getCause() != null ? e.getCause().getMessage() : "未知原因";
            log.error("登录失败: {}", reason);
            return "登录失败: " + reason;
        } catch (Exception e) {
            log.error("联通测试失败: {}", e.getMessage(), e);
            return "联通测试失败: " + e.getMessage();
        }
    }

    @PreDestroy
    public void destroy() {
        if (client != null) {
            log.info("关闭 ilink 客户端");
            client.close();
        }
    }

}
