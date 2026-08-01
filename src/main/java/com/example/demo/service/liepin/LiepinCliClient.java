package com.example.demo.service.liepin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 猎聘官方应聘方 {@code liepin-cli} 子进程客户端。
 *
 * <p>Token 优先级：子进程 {@code --token}（配置注入）&gt; 环境变量 {@code LIEPIN_USER_TOKEN} &gt; CLI 本地配置文件。</p>
 */
@Slf4j
@Component
public class LiepinCliClient {

    private final List<String> baseCommand;
    private final Duration processTimeout;
    private final String userToken;

    public LiepinCliClient(
            @Value("${liepin.cli.command:liepin-cli}") String command,
            @Value("${liepin.cli.args:}") String commandArgs,
            @Value("${liepin.cli.process-timeout:60s}") Duration processTimeout,
            @Value("${liepin.cli.user-token:${LIEPIN_USER_TOKEN:}}") String userToken) {
        this.baseCommand = buildBaseCommand(command, commandArgs);
        this.processTimeout = processTimeout;
        this.userToken = userToken == null ? "" : userToken.trim();
        log.info("liepin-cli 启动命令: {}", this.baseCommand);
    }

    public String jobSearch(String jobName, String address, Integer page)
            throws IOException, InterruptedException {
        List<String> args = new ArrayList<>();
        args.add("job");
        args.add("search");
        args.add("--job-name");
        args.add(jobName);
        if (address != null && !address.isBlank()) {
            args.add("--address");
            args.add(address.trim());
        }
        if (page != null && page > 0) {
            args.add("--page");
            args.add(String.valueOf(page));
        }
        return run(args);
    }

    public String resumeGet() throws IOException, InterruptedException {
        return run(List.of("resume", "get"));
    }

    public String jobApply(String jobId, String jobKind) throws IOException, InterruptedException {
        return run(List.of(
                "job", "apply",
                "--job-id", jobId,
                "--job-kind", jobKind));
    }

    public String authStatus() throws IOException, InterruptedException {
        return run(List.of("auth", "status"));
    }

    List<String> buildCommandLine(List<String> subCommand) {
        List<String> cmd = new ArrayList<>(baseCommand);
        if (!userToken.isBlank()) {
            cmd.add("--token");
            cmd.add(userToken);
        }
        cmd.addAll(subCommand);
        cmd.add("--output");
        cmd.add("json");
        return List.copyOf(cmd);
    }

    private String run(List<String> subCommand) throws IOException, InterruptedException {
        List<String> cmd = buildCommandLine(subCommand);
        long started = System.nanoTime();
        log.info("liepin-cli: {}", String.join(" ", redactToken(cmd)));

        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.redirectErrorStream(false);
        clearBrokenPythonEnv(builder);
        prependNodeToPath(builder);
        if (!userToken.isBlank()) {
            builder.environment().put("LIEPIN_USER_TOKEN", userToken);
        }
        Process process = builder.start();

        try {
            String stdout = readStream(process.getInputStream());
            String stderr = readStream(process.getErrorStream());
            boolean finished = process.waitFor(processTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("liepin-cli 子进程超时（" + processTimeout.toSeconds() + "s）");
            }
            int exitCode = process.exitValue();
            log.info("LATENCY stage=liepin_cli liepinCliMs={} exitCode={}",
                    (System.nanoTime() - started) / 1_000_000, exitCode);

            if (exitCode != 0) {
                String message = stderr.isBlank() ? stdout : stderr;
                if (message.isBlank()) {
                    message = "liepin-cli 退出码 " + exitCode;
                }
                throw new IOException(message.trim());
            }
            if (stdout.isBlank() && !stderr.isBlank()) {
                return stderr.trim();
            }
            return stdout.isBlank() ? "操作完成，无返回内容" : stdout.trim();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static String readStream(java.io.InputStream stream) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (!sb.isEmpty()) {
                    sb.append('\n');
                }
                sb.append(line);
            }
            return sb.toString();
        }
    }

    private static List<String> redactToken(List<String> cmd) {
        List<String> redacted = new ArrayList<>(cmd.size());
        boolean hideNext = false;
        for (String part : cmd) {
            if (hideNext) {
                redacted.add("***");
                hideNext = false;
                continue;
            }
            if ("--token".equals(part)) {
                redacted.add(part);
                hideNext = true;
                continue;
            }
            redacted.add(part);
        }
        return redacted;
    }

    private static List<String> buildBaseCommand(String command, String commandArgs) {
        List<String> parts = new ArrayList<>();
        parts.add(resolveCommand(command));
        if (commandArgs != null && !commandArgs.isBlank()) {
            for (String arg : commandArgs.split(",")) {
                String trimmed = arg.trim();
                if (!trimmed.isEmpty()) {
                    parts.add(trimmed);
                }
            }
        }
        return List.copyOf(parts);
    }

    private static String resolveCommand(String command) {
        String trimmed = command == null ? "" : command.trim();
        if (trimmed.isEmpty()) {
            trimmed = "liepin-cli";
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

    private static void clearBrokenPythonEnv(ProcessBuilder builder) {
        Map<String, String> env = builder.environment();
        env.remove("PYTHONHOME");
        env.remove("PYTHONPATH");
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
