package com.example.demo.desktop;

import com.example.demo.agent.AgentDispatcher;
import com.example.demo.agent.DesktopStreamingReplySender;
import com.example.demo.agent.handler.support.FileFlowService;
import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.VoiceReplyOptions;
import com.example.demo.service.file.SupportedFileTypes;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 桌面端聊天编排：校验请求、写 NDJSON 状态、调用 {@link AgentDispatcher}。
 *
 * <p>须携带有效 {@code desktopToken}；解析为微信 {@code wechatUserId} 后作为 Agent 用户主键，
 * 与微信侧共享记忆。图片消息在桌面端单轮完成：视觉模型先出描述，与用户文字合成一个 prompt 进 LLM，
 * 不复用微信「暂存图片等下一句」的两段式流程。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesktopChatService {

    private static final int DELTA_CHUNK_SIZE = 16;

    /** 单张上传图片上限（10MB，与 agent.file.max-bytes 默认一致）。 */
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    /** 纯图片（无文字）时的默认指令。 */
    private static final String DEFAULT_IMAGE_QUESTION = "请描述这张图片";

    /** 纯文件（无文字）时的默认指令。 */
    private static final String DEFAULT_FILE_QUESTION = "请总结这个文件的内容";

    /** 未绑定或 token 无效时的统一提示。 */
    private static final String AUTH_REQUIRED_MESSAGE = "请先扫码绑定微信";

    private final AgentDispatcher agentDispatcher;
    private final ContextMemory contextMemory;
    private final ImageFlowService imageFlowService;
    private final FileFlowService fileFlowService;
    private final DesktopBindService desktopBindService;

    /**
     * 处理一轮流式聊天并写入 NDJSON。
     *
     * @param request 会话与消息（须含有效 desktopToken）
     * @param out     HTTP 响应输出流
     * @throws IOException 写出失败时抛出
     */
    public void streamChat(DesktopChatRequest request, OutputStream out) throws IOException {
        streamChat(request, out, null);
    }

    /**
     * 处理一轮流式聊天并写入 NDJSON。
     *
     * @param request  会话与消息（须含有效 desktopToken）
     * @param out      HTTP 响应输出流
     * @param response 可选；非空时每行后 {@code flushBuffer}，减少容器缓冲
     * @throws IOException 写出失败时抛出
     */
    public void streamChat(
            DesktopChatRequest request, OutputStream out, HttpServletResponse response)
            throws IOException {
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        Consumer<String> lineWriter = line -> {
            try {
                writer.write(line);
                writer.flush();
                out.flush();
                if (response != null) {
                    response.flushBuffer();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        if (request == null || request.sessionId() == null || request.sessionId().isBlank()) {
            writeLine(writer, DesktopNdjson.error("sessionId 不能为空"));
            return;
        }
        Optional<String> wechatUserId = resolveWechatUserId(request.desktopToken());
        if (wechatUserId.isEmpty()) {
            writeLine(writer, DesktopNdjson.error(AUTH_REQUIRED_MESSAGE));
            return;
        }
        boolean textBlank = request.message() == null || request.message().isBlank();
        if (textBlank && !request.hasImage() && !request.hasFile()) {
            writeLine(writer, DesktopNdjson.error("message 不能为空"));
            return;
        }
        byte[] imageBytes = null;
        if (request.hasImage()) {
            try {
                imageBytes = Base64.getDecoder().decode(request.imageBase64().trim());
            } catch (IllegalArgumentException e) {
                writeLine(writer, DesktopNdjson.error("图片 base64 解码失败"));
                return;
            }
            if (imageBytes.length > MAX_IMAGE_BYTES) {
                writeLine(writer, DesktopNdjson.error("图片过大，最大支持 10MB"));
                return;
            }
        }
        byte[] fileBytes = null;
        if (request.hasFile()) {
            if (!SupportedFileTypes.isSupported(request.fileName().trim())) {
                writeLine(writer, DesktopNdjson.error(
                        "暂不支持该格式，目前支持 " + SupportedFileTypes.supportedDescription()));
                return;
            }
            try {
                fileBytes = Base64.getDecoder().decode(request.fileBase64().trim());
            } catch (IllegalArgumentException e) {
                writeLine(writer, DesktopNdjson.error("文件 base64 解码失败"));
                return;
            }
            if (fileBytes.length > MAX_IMAGE_BYTES) {
                writeLine(writer, DesktopNdjson.error("文件过大，最大支持 10MB"));
                return;
            }
        }
        writeLine(writer, DesktopNdjson.status("accepted"));
        String userId = wechatUserId.get();
        com.example.demo.agent.memory.SessionContext.setSessionId(request.sessionId());
        var sender = new DesktopStreamingReplySender(lineWriter, DELTA_CHUNK_SIZE);
        try {
            if (request.voiceOrigin()) {
                contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.voiceInput());
            }
            writeLine(writer, DesktopNdjson.status("thinking"));
            String text = textBlank ? null : request.message().trim();
            if (imageBytes != null) {
                dispatchWithImage(userId, text, imageBytes, sender, writer);
            } else if (fileBytes != null) {
                dispatchWithFile(userId, text, request.fileName().trim(), fileBytes, sender, writer);
            } else {
                agentDispatcher.dispatchText(userId, text, sender);
            }
            sender.finish();
        } catch (Exception e) {
            log.error("桌面聊天失败 userId={}: {}", userId, e.getMessage(), e);
            writeLine(writer, DesktopNdjson.error(
                    e.getMessage() != null ? e.getMessage() : "处理失败"));
        } finally {
            com.example.demo.agent.memory.SessionContext.clear();
        }
    }

    /**
     * 根据 desktopToken 解析微信用户 ID。
     *
     * @param desktopToken 长期凭证；空则视为未登录
     * @return 绑定的 wechatUserId；无效时 empty
     */
    private Optional<String> resolveWechatUserId(String desktopToken) {
        if (desktopToken == null || desktopToken.isBlank()) {
            return Optional.empty();
        }
        return desktopBindService.resolveToken(desktopToken.trim());
    }

    /**
     * 文件单轮处理：暂存文件（供 file_read 工具读取），文件说明与文字合成 prompt 后文字派发。
     *
     * @param userId    用户 ID（微信 wechatUserId）
     * @param text      用户文字；纯文件时为 {@code null}，用默认指令
     * @param fileName  文件名（含后缀，已过白名单校验）
     * @param fileBytes 文件二进制
     * @param sender    回复出口
     * @param writer    NDJSON 写出器
     * @throws Exception 派发失败时抛出
     */
    private void dispatchWithFile(String userId, String text, String fileName, byte[] fileBytes,
                                  DesktopStreamingReplySender sender, Writer writer) throws Exception {
        contextMemory.savePendingFile(userId, fileBytes, fileName);
        String question = (text == null || text.isBlank()) ? DEFAULT_FILE_QUESTION : text;
        agentDispatcher.dispatchText(userId,
                fileFlowService.buildFilePrompt(fileName, question), sender);
    }

    /**
     * 图片单轮处理：视觉模型出描述后与用户文字合成 prompt，再走文字派发。
     *
     * @param userId     用户 ID（微信 wechatUserId）
     * @param text       用户文字；纯图片时为 {@code null}，用默认指令
     * @param imageBytes 图片二进制
     * @param sender     回复出口
     * @param writer     NDJSON 写出器
     * @throws Exception 视觉分析或派发失败时抛出
     */
    private void dispatchWithImage(String userId, String text, byte[] imageBytes,
                                   DesktopStreamingReplySender sender, Writer writer) throws Exception {
        writeLine(writer, DesktopNdjson.status("正在分析图片…"));
        imageFlowService.cacheLastImageBytes(userId, imageBytes);
        String visualDesc = imageFlowService.analyzeImage(imageBytes);
        String question = (text == null || text.isBlank()) ? DEFAULT_IMAGE_QUESTION : text;
        agentDispatcher.dispatchText(userId,
                imageFlowService.buildCombinedPrompt(visualDesc, question), sender);
    }

    private static void writeLine(Writer writer, DesktopNdjson event) throws IOException {
        writer.write(event.toLine());
        writer.flush();
    }
}
