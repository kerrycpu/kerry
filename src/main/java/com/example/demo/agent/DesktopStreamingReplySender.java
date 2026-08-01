package com.example.demo.agent;

import com.example.demo.desktop.DesktopNdjson;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * 桌面端流式回复：将 {@link ReplySender#sendText} 拆成 NDJSON {@code delta}，结束时写 {@code done}。
 *
 * <p>单请求单实例，非线程安全。图片/文件在 Phase B 仅发 {@code status} 提示，不传二进制。</p>
 */
public final class DesktopStreamingReplySender implements ReplySender {

    private final Consumer<String> lineWriter;
    private final int chunkSize;
    private final StringBuilder fullText = new StringBuilder();

    /**
     * @param lineWriter 每行 NDJSON 写出回调
     * @param chunkSize  {@code delta} 单块最大字符数（至少 1）
     */
    public DesktopStreamingReplySender(Consumer<String> lineWriter, int chunkSize) {
        this.lineWriter = lineWriter;
        this.chunkSize = Math.max(1, chunkSize);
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
        fullText.append(text);
        emitChunks(text);
    }

    @Override
    public void sendImage(String userId, byte[] data, String fileName, String caption) throws IOException {
        writeLine(DesktopNdjson.status("image:" + safeName(fileName)));
    }

    @Override
    public void sendFile(String userId, byte[] data, String fileName, String caption) throws IOException {
        writeLine(DesktopNdjson.status("file:" + safeName(fileName)));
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

    private static String safeName(String fileName) {
        return fileName == null || fileName.isBlank() ? "unknown" : fileName;
    }
}
