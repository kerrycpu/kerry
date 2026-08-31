package com.example.demo.service.feishu;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.stdio.StdioMcpTransport;
import dev.langchain4j.service.tool.ToolExecutionResult;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 飞书 MCP Server 客户端（stdio），懒加载避免阻塞启动。
 */
@Slf4j
@Component
public class FeishuMcpClient {

    private final String command;
    private final List<String> cmdArgs;
    private final Duration callTimeout;
    private final String appId;
    private final String appSecret;
    private final String cookie;
    private final String userAccessToken;
    private final String userRefreshToken;
    private final boolean enabled;
    private final boolean configured;
    private volatile McpClient mcpClient;
    private final AtomicBoolean initAttempted = new AtomicBoolean(false);

    /**
     * @param command           启动命令，默认 npx
     * @param args              命令参数，逗号分隔
     * @param enabled           是否启用
     * @param startupTimeout    启动超时（预留）
     * @param callTimeout       工具调用超时
     * @param appId             飞书 App ID
     * @param appSecret         飞书 App Secret
     * @param authMode          认证模式（预留）
     * @param cookie            用户 Cookie（可选）
     * @param userAccessToken   OAuth UAT（可选）
     * @param userRefreshToken  OAuth refresh（可选）
     */
    public FeishuMcpClient(
            @Value("${feishu.mcp.command:npx}") String command,
            @Value("${feishu.mcp.args:-y,feishu-user-plugin}") String args,
            @Value("${feishu.mcp.enabled:true}") boolean enabled,
            @Value("${feishu.mcp.startup-timeout:PT20S}") Duration startupTimeout,
            @Value("${feishu.mcp.call-timeout:PT45S}") Duration callTimeout,
            @Value("${feishu.app-id:}") String appId,
            @Value("${feishu.app-secret:}") String appSecret,
            @Value("${feishu.auth-mode:app}") String authMode,
            @Value("${feishu.cookie:}") String cookie,
            @Value("${feishu.user-access-token:}") String userAccessToken,
            @Value("${feishu.user-refresh-token:}") String userRefreshToken) {
        this.command = command;
        this.cmdArgs = List.of(args.split(","));
        this.enabled = enabled;
        this.callTimeout = callTimeout;
        this.appId = appId;
        this.appSecret = appSecret;
        this.cookie = cookie;
        this.userAccessToken = userAccessToken;
        this.userRefreshToken = userRefreshToken;
        this.configured = !appId.isBlank() && !appSecret.isBlank();
        log.info("飞书 MCP 客户端就绪: command={} configured={}", command, configured);
    }

    private void ensureStarted() {
        if (mcpClient != null) {
            return;
        }
        if (!initAttempted.compareAndSet(false, true)) {
            return;
        }
        if (!enabled || !configured) {
            return;
        }
        try {
            List<String> fullCmd = new java.util.ArrayList<>();
            fullCmd.add(command);
            fullCmd.addAll(cmdArgs);
            Map<String, String> env = buildEnvironment();

            mcpClient = new DefaultMcpClient.Builder()
                    .clientName("feishu")
                    .transport(new StdioMcpTransport.Builder()
                            .command(fullCmd)
                            .environment(env)
                            .logEvents(true)
                            .build())
                    .toolExecutionTimeout(callTimeout)
                    .build();
            log.info("飞书 MCP 进程已启动");
        } catch (Exception e) {
            mcpClient = null;
            initAttempted.set(false);
            log.warn("飞书 MCP 启动失败: {}", e.getMessage());
        }
    }

    private Map<String, String> buildEnvironment() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("LARK_APP_ID", appId);
        env.put("LARK_APP_SECRET", appSecret);
        if (!cookie.isBlank()) {
            env.put("LARK_COOKIE", cookie);
        }
        if (!userAccessToken.isBlank()) {
            env.put("LARK_USER_ACCESS_TOKEN", userAccessToken);
        }
        if (!userRefreshToken.isBlank()) {
            env.put("LARK_USER_REFRESH_TOKEN", userRefreshToken);
        }
        return env;
    }

    /**
     * 调用飞书 MCP 工具。
     *
     * @param toolName MCP 工具名
     * @param args     JSON 参数字符串
     * @return 工具结果或错误提示
     */
    public String callTool(String toolName, String args) {
        ensureStarted();
        if (mcpClient == null) {
            return "错误：飞书 MCP 未配置（需 feishu.app-id 与 feishu.app-secret）";
        }
        long t0 = System.nanoTime();
        try {
            ToolExecutionResult executed = mcpClient.executeTool(
                    ToolExecutionRequest.builder().name(toolName).arguments(args).build());
            String r = executed.resultText();
            log.info("LATENCY stage=feishu_mcp ms={} tool={}", (System.nanoTime() - t0) / 1_000_000, toolName);
            return r;
        } catch (Exception e) {
            log.warn("飞书 MCP 失败: {}", e.getMessage());
            return "错误：" + e.getMessage();
        }
    }

    /**
     * 是否已配置 OAuth 用户令牌（文档会以用户身份创建，出现在个人云盘）。
     *
     * @return true 表示已配置 UAT
     */
    public boolean hasUserAccessToken() {
        return userAccessToken != null && !userAccessToken.isBlank();
    }

    /**
     * 是否已配置 App 凭证（ID + Secret 均非空）。
     *
     * @return true 表示可暴露飞书 Tool
     */
    public boolean isConfigured() {
        return configured;
    }

    @PreDestroy
    public void destroy() {
        if (mcpClient != null) {
            try {
                mcpClient.close();
            } catch (Exception ignored) {
            }
        }
    }
}
