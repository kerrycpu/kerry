package com.example.demo.service.excel;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.stdio.StdioMcpTransport;
import dev.langchain4j.service.tool.ToolExecutionResult;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Excel MCP Server 客户端（stdio），懒加载避免阻塞启动。
 */
@Slf4j
@Component
public class ExcelMcpClient {

    private final String command;
    private final List<String> cmdArgs;
    private final Duration callTimeout;
    private final Path dataDir;
    private final boolean enabled;
    private volatile McpClient mcpClient;
    private final AtomicBoolean initAttempted = new AtomicBoolean(false);

    public ExcelMcpClient(
            @Value("${excel.mcp.command:uvx}") String command,
            @Value("${excel.mcp.args:excel-mcp-server,stdio}") String args,
            @Value("${excel.mcp.enabled:true}") boolean enabled,
            @Value("${excel.mcp.startup-timeout:PT15S}") Duration startupTimeout,
            @Value("${excel.mcp.call-timeout:PT30S}") Duration callTimeout,
            @Value("${excel.data.dir:${user.dir}/data/excel}") String dataDir) {
        this.command = command;
        this.cmdArgs = List.of(args.split(","));
        this.enabled = enabled;
        this.callTimeout = callTimeout;
        this.dataDir = Paths.get(dataDir).toAbsolutePath();
        log.info("Excel MCP 客户端就绪: command={}", command);
        try { Files.createDirectories(this.dataDir); } catch (IOException ignored) {}
    }

    private void ensureStarted() {
        if (mcpClient != null) return;
        if (!initAttempted.compareAndSet(false, true)) return;
        if (!enabled) return;
        try {
            List<String> fullCmd = new java.util.ArrayList<>();
            fullCmd.add(command);
            fullCmd.addAll(cmdArgs);
            java.util.Map<String, String> env = new java.util.LinkedHashMap<>();
            env.put("EXCEL_FILES_PATH", dataDir.toString());
            env.put("PYTHONNOUSERSITE", "1");
            mcpClient = new DefaultMcpClient.Builder()
                    .clientName("excel")
                    .transport(new StdioMcpTransport.Builder()
                            .command(fullCmd)
                            .environment(env)
                            .logEvents(true)
                            .build())
                    .toolExecutionTimeout(callTimeout)
                    .build();
            // 升级后可在 debug 日志调用 listTools()；启动路径仍不强制 listTools，避免 MCP 进程未装时阻塞启动
            log.info("Excel MCP 进程已启动, dataDir={}", dataDir);
        } catch (Exception e) {
            mcpClient = null;
            initAttempted.set(false);
            log.warn("Excel MCP 启动失败: {}", e.getMessage());
        }
    }

    /**
     * 调用 Excel MCP 工具。
     *
     * @param toolName MCP 工具名
     * @param args     JSON 参数字符串
     * @return 工具结果或错误提示
     */
    public String callTool(String toolName, String args) {
        ensureStarted();
        if (mcpClient == null) return "错误：Excel MCP 未启动（需 Python 3.10+ 和 excel-mcp-server）";
        long t0 = System.nanoTime();
        try {
            ToolExecutionResult executed = mcpClient.executeTool(
                    ToolExecutionRequest.builder().name(toolName).arguments(args).build());
            String r = executed.resultText();
            log.info("LATENCY stage=excel_mcp ms={} tool={}", (System.nanoTime() - t0) / 1_000_000, toolName);
            return r;
        } catch (Exception e) {
            log.warn("Excel MCP 失败: {}", e.getMessage());
            return "错误：" + e.getMessage();
        }
    }

    /**
     * 将用户传入的相对文件名解析为沙箱内绝对路径。
     *
     * @param fileName 相对 data/excel/ 的文件名
     * @return 绝对路径
     */
    public Path resolvePath(String fileName) {
        if (fileName.contains("..")) {
            throw new SecurityException("路径穿越: " + fileName);
        }
        if (fileName.startsWith("/") || fileName.contains(":")) {
            throw new SecurityException("绝对路径: " + fileName);
        }
        return dataDir.resolve(fileName);
    }

    /**
     * 转为 Excel MCP stdio 模式所需的绝对 filepath。
     *
     * <p>excel-mcp stdio 不读取 {@code EXCEL_FILES_PATH}，只接受绝对路径；
     * 用户侧仍只传相对 {@code data/excel} 的文件名，由本方法完成沙箱解析。</p>
     *
     * @param fileName 相对文件名
     * @return 沙箱内绝对路径，如 {@code D:/project/data/excel/report.xlsx}
     */
    public String toMcpFilePath(String fileName) {
        return resolvePath(fileName).toAbsolutePath().normalize().toString();
    }

    /**
     * MCP 是否启用。
     *
     * @return true 表示配置开启
     */
    public boolean isEnabled() {
        return enabled;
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
