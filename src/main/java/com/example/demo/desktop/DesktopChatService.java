package com.example.demo.desktop;

import com.example.demo.agent.AgentDispatcher;
import com.example.demo.agent.DesktopStreamingReplySender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * 桌面端聊天编排：校验请求、写 NDJSON 状态、调用 {@link AgentDispatcher}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesktopChatService {

    private static final int DELTA_CHUNK_SIZE = 16;

    private final AgentDispatcher agentDispatcher;

    /**
     * 处理一轮流式聊天并写入 NDJSON。
     *
     * @param request 会话与消息
     * @param out     HTTP 响应输出流
     * @throws IOException 写出失败时抛出
     */
    public void streamChat(DesktopChatRequest request, OutputStream out) throws IOException {
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        Consumer<String> lineWriter = line -> {
            try {
                writer.write(line);
                writer.flush();
                out.flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        if (request == null || request.sessionId() == null || request.sessionId().isBlank()) {
            writeLine(writer, DesktopNdjson.error("sessionId 不能为空"));
            return;
        }
        if (request.message() == null || request.message().isBlank()) {
            writeLine(writer, DesktopNdjson.error("message 不能为空"));
            return;
        }
        writeLine(writer, DesktopNdjson.status("accepted"));
        String userId = "desktop:" + request.sessionId().trim();
        var sender = new DesktopStreamingReplySender(lineWriter, DELTA_CHUNK_SIZE);
        try {
            writeLine(writer, DesktopNdjson.status("thinking"));
            agentDispatcher.dispatchText(userId, request.message().trim(), sender);
            sender.finish();
        } catch (Exception e) {
            log.error("桌面聊天失败 userId={}: {}", userId, e.getMessage(), e);
            writeLine(writer, DesktopNdjson.error(
                    e.getMessage() != null ? e.getMessage() : "处理失败"));
        }
    }

    private static void writeLine(Writer writer, DesktopNdjson event) throws IOException {
        writer.write(event.toLine());
        writer.flush();
    }
}
