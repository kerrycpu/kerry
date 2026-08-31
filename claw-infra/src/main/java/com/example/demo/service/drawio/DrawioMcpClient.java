package com.example.demo.service.drawio;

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
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Draw.io MCP Server 客户端（stdio），懒加载避免阻塞启动。
 */
@Slf4j
@Component
public class DrawioMcpClient {

    private final String command;
    private final List<String> cmdArgs;
    private final Duration callTimeout;
    private final boolean enabled;
    private volatile McpClient mcpClient;
    private final AtomicBoolean initAttempted = new AtomicBoolean(false);

    public DrawioMcpClient(
            @Value("${drawio.mcp.command:npx}") String command,
            @Value("${drawio.mcp.args:-y,@drawio/mcp}") String args,
            @Value("${drawio.mcp.enabled:true}") boolean enabled,
            @Value("${drawio.mcp.call-timeout:PT30S}") Duration callTimeout) {
        this.command = command;
        this.cmdArgs = List.of(args.split(","));
        this.enabled = enabled;
        this.callTimeout = callTimeout;
        log.info("Draw.io MCP 客户端就绪: command={}", command);
    }

    private void ensureStarted() {
        if (mcpClient != null) return;
        if (!initAttempted.compareAndSet(false, true)) return; // 已尝试过
        if (!enabled) return;

        try {
            List<String> fullCmd = new java.util.ArrayList<>();
            fullCmd.add(command);
            fullCmd.addAll(cmdArgs);
            mcpClient = new DefaultMcpClient.Builder()
                    .clientName("drawio")
                    .transport(new StdioMcpTransport.Builder().command(fullCmd).logEvents(true).build())
                    .toolExecutionTimeout(callTimeout)
                    .build();
            log.info("Draw.io MCP 进程已启动");
        } catch (Exception e) {
            mcpClient = null;
            initAttempted.set(false);
            log.warn("Draw.io MCP 启动失败: {}", e.getMessage());
        }
    }

    /**
     * MCP 是否启用。
     *
     * @return true 表示配置开启
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 调用 Draw.io MCP 工具。
     *
     * @param toolName MCP 工具名
     * @param args     JSON 参数字符串
     * @return 工具结果或错误提示
     */
    public String callTool(String toolName, String args) {
        ensureStarted();
        if (mcpClient == null) return "错误：Draw.io MCP 未启动";
        long t0 = System.nanoTime();
        try {
            ToolExecutionResult executed = mcpClient.executeTool(
                    ToolExecutionRequest.builder().name(toolName).arguments(args).build());
            String r = executed.resultText();
            log.info("LATENCY stage=drawio_mcp ms={} tool={}",
                    (System.nanoTime() - t0) / 1_000_000, toolName);
            return r;
        } catch (Exception e) {
            log.warn("Draw.io MCP 失败: {}", e.getMessage());
            return "错误：" + e.getMessage();
        }
    }

    @PreDestroy
    public void destroy() {
        if (mcpClient != null) { try { mcpClient.close(); } catch (Exception ignored) {} }
    }
}
