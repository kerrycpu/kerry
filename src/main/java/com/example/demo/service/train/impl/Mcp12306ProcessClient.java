package com.example.demo.service.train.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 通过 stdio 调用 {@code npx 12306-mcp}（Joooook/12306-mcp）的 MCP 客户端。
 */
@Slf4j
@Component
public class Mcp12306ProcessClient {

    private static final String PROTOCOL_VERSION = "2024-11-05";

    private final ObjectMapper objectMapper;
    private final List<String> command;
    private final Duration processTimeout;

    /**
     * @param objectMapper   JSON 解析器
     * @param command        启动命令，默认 npx
     * @param commandArgs    命令参数，默认 -y,12306-mcp
     * @param processTimeout 子进程超时
     */
    @Autowired
    public Mcp12306ProcessClient(
            ObjectMapper objectMapper,
            @Value("${train.mcp.command:npx}") String command,
            @Value("${train.mcp.args:-y,12306-mcp}") String commandArgs,
            @Value("${train.mcp.process-timeout:45s}") Duration processTimeout) {
        this.objectMapper = objectMapper;
        this.command = buildCommand(command, commandArgs);
        this.processTimeout = processTimeout;
        log.info("12306-mcp 启动命令: {}", this.command);
    }

    /**
     * 调用 12306-mcp 工具并返回文本结果。
     *
     * @param toolName  MCP 工具名，如 get-tickets
     * @param arguments 工具参数
     * @return 工具返回的正文；以 Error: 开头表示业务失败
     * @throws IOException          进程或 IO 失败
     * @throws InterruptedException 等待被中断
     */
    public String callTool(String toolName, Map<String, Object> arguments)
            throws IOException, InterruptedException {
        long started = System.nanoTime();
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        prependNodeToPath(builder);
        Process process = builder.start();

        try {
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    process.getOutputStream(), StandardCharsets.UTF_8)) {
                writeLine(writer, initializeRequest(1));
                writeLine(writer, initializedNotification());
                writeLine(writer, toolCallRequest(2, toolName, arguments));
            }

            String text = readToolText(process, 2);
            boolean finished = process.waitFor(processTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("12306-mcp 子进程超时（" + processTimeout.toSeconds() + "s）");
            }
            if (process.exitValue() != 0) {
                log.warn("12306-mcp 退出码={}", process.exitValue());
            }
            log.info("LATENCY stage=train_mcp trainMcpMs={} tool={}",
                    (System.nanoTime() - started) / 1_000_000, toolName);
            return text;
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private String readToolText(Process process, int expectedId) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode root = objectMapper.readTree(line);
                if (root.path("id").asInt(-1) != expectedId) {
                    continue;
                }
                JsonNode error = root.get("error");
                if (error != null && !error.isNull()) {
                    return "Error: " + error.path("message").asText("MCP 调用失败");
                }
                return extractText(root.path("result"));
            }
        }
        throw new IOException("12306-mcp 未返回工具结果");
    }

    private String extractText(JsonNode result) {
        JsonNode content = result.path("content");
        if (content.isArray() && !content.isEmpty()) {
            return content.get(0).path("text").asText("");
        }
        return result.toString();
    }

    private String initializeRequest(int id) throws IOException {
        Map<String, Object> params = Map.of(
                "protocolVersion", PROTOCOL_VERSION,
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "306-token", "version", "1.0"));
        return jsonRpc(id, "initialize", params);
    }

    private String initializedNotification() throws IOException {
        return objectMapper.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "method", "notifications/initialized"));
    }

    private String toolCallRequest(int id, String toolName, Map<String, Object> arguments)
            throws IOException {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        params.put("arguments", arguments);
        return jsonRpc(id, "tools/call", params);
    }

    private String jsonRpc(int id, String method, Map<String, Object> params) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", id);
        body.put("method", method);
        body.put("params", params);
        return objectMapper.writeValueAsString(body);
    }

    private void writeLine(OutputStreamWriter writer, String line) throws IOException {
        writer.write(line);
        writer.write('\n');
        writer.flush();
    }

    private List<String> buildCommand(String command, String commandArgs) {
        List<String> parts = new ArrayList<>();
        parts.add(resolveCommand(command));
        for (String arg : commandArgs.split(",")) {
            String trimmed = arg.trim();
            if (!trimmed.isEmpty()) {
                parts.add(trimmed);
            }
        }
        return List.copyOf(parts);
    }

    /**
     * Windows 上 Java 子进程常找不到 PATH 里的 npx，需解析为 npx.cmd 绝对路径。
     */
    private static String resolveCommand(String command) {
        String trimmed = command == null ? "" : command.trim();
        if (trimmed.isEmpty()) {
            trimmed = "npx";
        }
        if (containsPathSeparator(trimmed) || trimmed.endsWith(".cmd") || trimmed.endsWith(".exe")) {
            return trimmed;
        }
        if (!isWindows() || !"npx".equalsIgnoreCase(trimmed)) {
            return trimmed;
        }
        Path npxCmd = findNpxCmd();
        return npxCmd != null ? npxCmd.toString() : "npx.cmd";
    }

    private static void prependNodeToPath(ProcessBuilder builder) {
        Path nodeDir = findNodeDirectory();
        if (nodeDir == null) {
            return;
        }
        Map<String, String> env = builder.environment();
        String pathKey = env.keySet().stream()
                .filter(k -> "PATH".equalsIgnoreCase(k))
                .findFirst()
                .orElse("Path");
        String current = env.getOrDefault(pathKey, "");
        String nodePath = nodeDir.toString();
        if (!current.toLowerCase(Locale.ROOT).contains(nodePath.toLowerCase(Locale.ROOT))) {
            env.put(pathKey, nodePath + ";" + current);
        }
    }

    private static Path findNpxCmd() {
        Path nodeDir = findNodeDirectory();
        if (nodeDir == null) {
            return null;
        }
        Path npxCmd = nodeDir.resolve("npx.cmd");
        return Files.isRegularFile(npxCmd) ? npxCmd : null;
    }

    private static Path findNodeDirectory() {
        Path defaultDir = Path.of("C:\\Program Files\\nodejs");
        if (Files.isRegularFile(defaultDir.resolve("npx.cmd"))) {
            return defaultDir;
        }
        String nodeHome = System.getenv("NODE_HOME");
        if (nodeHome != null && !nodeHome.isBlank()) {
            Path fromEnv = Path.of(nodeHome);
            if (Files.isRegularFile(fromEnv.resolve("npx.cmd"))) {
                return fromEnv;
            }
        }
        String pathEnv = System.getenv("Path");
        if (pathEnv != null) {
            for (String segment : pathEnv.split(";")) {
                if (segment.isBlank()) {
                    continue;
                }
                Path dir = Path.of(segment.trim());
                if (Files.isRegularFile(dir.resolve("npx.cmd"))) {
                    return dir;
                }
            }
        }
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean containsPathSeparator(String value) {
        return value.indexOf('\\') >= 0 || value.indexOf('/') >= 0;
    }
}
