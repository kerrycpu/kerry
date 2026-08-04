package com.example.demo.agent;

import com.example.demo.desktop.DesktopNdjson;
import com.example.demo.service.reply.ReplySender;

import java.io.IOException;
import java.util.Base64;
import java.util.function.Consumer;

/**
 * 桌面端流式回复：将 {@link ReplySender#sendText} 拆成 NDJSON {@code delta}，结束时写 {@code done}。
 *
 * <p>单请求单实例，非线程安全。图片/文件以 base64 内联进 {@code image}/{@code file} 事件，
 * 单附件超过 {@link #MAX_ATTACHMENT_BYTES} 降级为 {@code status} 提示。</p>
 */
public final class DesktopStreamingReplySender implements ReplySender {

    /** 单附件内联上限（10MB），超出降级为 status，防止单行 NDJSON 过大。 */
    static final int MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024;

    private final Consumer<String> lineWriter;
    private final int chunkSize;
    private final StringBuilder fullText = new StringBuilder();
    private boolean liveStreamed;

    /**
     * @param lineWriter 每行 NDJSON 写出回调
     * @param chunkSize  {@code delta} 单块最大字符数（至少 1）
     */
    public DesktopStreamingReplySender(Consumer<String> lineWriter, int chunkSize) {
        this.lineWriter = lineWriter;
        this.chunkSize = Math.max(1, chunkSize);
    }

    @Override
    public boolean supportsLiveTextStream() {
        return true;
    }

    @Override
    public boolean hasStreamedText() {
        return liveStreamed;
    }

    /**
     * LLM 真流式增量：立刻写一行 {@code delta}，不再二次切块。
     *
     * @param userId 用户 ID（桌面通道忽略）
     * @param delta  增量文字
     */
    @Override
    public void sendTextDelta(String userId, String delta) throws IOException {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        liveStreamed = true;
        fullText.append(delta);
        writeLine(DesktopNdjson.delta(delta));
    }

    /**
     * 思考过程增量 → NDJSON {@code thinking}。
     *
     * @param userId 用户 ID（桌面通道忽略）
     * @param delta  增量思考文字
     */
    @Override
    public void sendThinkingDelta(String userId, String delta) throws IOException {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        writeLine(DesktopNdjson.thinking(delta));
    }

    /**
     * 写出 {@code done} 事件（含本轮完整文字）。
     *
     * @throws IOException 写出失败时抛出
     */
    public void finish() throws IOException {
        writeLine(DesktopNdjson.done(fullText.toString()));
    }

    @Override
    public void sendText(String userId, String text) throws IOException {
        if (text == null || text.isBlank()) {
            return;
        }
        // 真流式已下发完整正文时，ReplyService 再调 sendText 会重复；跳过相同全文
        if (liveStreamed && text.contentEquals(fullText)) {
            return;
        }
        fullText.append(text);
        emitChunks(text);
    }

    @Override
    public void sendImage(String userId, byte[] data, String fileName, String caption) throws IOException {
        if (oversized(data)) {
            writeLine(DesktopNdjson.status("image-too-large:" + safeName(fileName)));
            return;
        }
        writeLine(DesktopNdjson.image(safeName(fileName), encode(data)));
    }

    @Override
    public void sendFile(String userId, byte[] data, String fileName, String caption) throws IOException {
        if (oversized(data)) {
            writeLine(DesktopNdjson.status("file-too-large:" + safeName(fileName)));
            return;
        }
        writeLine(DesktopNdjson.file(safeName(fileName), encode(data)));
    }

    private void emitChunks(String text) throws IOException {
        int i = 0;
        while (i < text.length()) {
            int end = Math.min(i + chunkSize, text.length());
            writeLine(DesktopNdjson.delta(text.substring(i, end)));
            i = end;
        }
    }

    private void writeLine(DesktopNdjson event) throws IOException {
        try {
            lineWriter.accept(event.toLine());
        } catch (RuntimeException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw new IOException("NDJSON 写出失败", e);
        }
    }

    /**
     * 桌面端支持语音回复：TTS MP3 经 {@code file} 事件下发，前端以内联播放器展示。
     *
     * @return 始终 true
     */
    @Override
    public boolean supportsVoiceFile() {
        return true;
    }

    private static boolean oversized(byte[] data) {
        return data == null || data.length > MAX_ATTACHMENT_BYTES;
    }

    private static String encode(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    private static String safeName(String fileName) {
        return fileName == null || fileName.isBlank() ? "unknown" : fileName;
    }
}
