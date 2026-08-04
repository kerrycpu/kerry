package com.example.demo.agent;

import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
import com.github.wechat.ilink.sdk.ILinkClient;

import java.io.IOException;

/**
 * 装饰 {@link ReplySender}，采集本轮发给用户的回复摘要，供 Skill 短期记忆写入。
 */
public final class RecordingReplySender implements ReplySender {

    private final ReplySender delegate;
    private final StringBuilder assistantReply = new StringBuilder();

    private RecordingReplySender(ReplySender delegate) {
        this.delegate = delegate;
    }

    /**
     * 包装 iLink 客户端并开启回复采集。
     *
     * @param client 真实客户端
     * @return 可传给 Skill 的发送器与采集句柄
     */
    public static Wrapped wrap(ILinkClient client) {
        return wrap(IlinkReplySender.from(client));
    }

    /**
     * 包装任意 {@link ReplySender} 并开启回复采集。
     *
     * @param delegate 真实发送器（如桌面流式 sender）
     * @return 可传给 Skill 的发送器与采集句柄
     */
    public static Wrapped wrap(ReplySender delegate) {
        RecordingReplySender recorder = new RecordingReplySender(delegate);
        return new Wrapped(recorder, recorder);
    }

    /**
     * @return 本轮已采集的回复摘要
     */
    public String collectedReply() {
        return assistantReply.toString().trim();
    }

    /**
     * @return 是否采集到至少一条回复
     */
    public boolean hasReply() {
        return !assistantReply.isEmpty();
    }

    @Override
    public void sendText(String userId, String text) throws IOException {
        appendPart(text);
        delegate.sendText(userId, text);
    }

    @Override
    public boolean supportsLiveTextStream() {
        return delegate.supportsLiveTextStream();
    }

    @Override
    public boolean hasStreamedText() {
        return delegate.hasStreamedText();
    }

    @Override
    public boolean supportsVoiceFile() {
        return delegate.supportsVoiceFile();
    }

    @Override
    public void sendTextDelta(String userId, String delta) throws IOException {
        // 增量拼接，不加换行（与整段 sendText 不同）
        if (delta != null && !delta.isEmpty()) {
            assistantReply.append(delta);
        }
        delegate.sendTextDelta(userId, delta);
    }

    @Override
    public void sendThinkingDelta(String userId, String delta) throws IOException {
        // 思考过程不写入短期记忆摘要，仅转发
        delegate.sendThinkingDelta(userId, delta);
    }

    @Override
    public void sendImage(String userId, byte[] data, String fileName, String caption) throws IOException {
        appendPart("[图片:" + (fileName == null || fileName.isBlank() ? "image" : fileName) + "]");
        delegate.sendImage(userId, data, fileName, caption);
    }

    @Override
    public void sendFile(String userId, byte[] data, String fileName, String caption) throws IOException {
        appendPart("[文件:" + (fileName == null || fileName.isBlank() ? "file" : fileName) + "]");
        delegate.sendFile(userId, data, fileName, caption);
    }

    private void appendPart(String part) {
        if (part == null || part.isBlank()) {
            return;
        }
        if (!assistantReply.isEmpty()) {
            assistantReply.append('\n');
        }
        assistantReply.append(part.trim());
    }

    /**
     * 包装结果。
     *
     * @param sender   带采集的发送器
     * @param recorder 采集器
     */
    public record Wrapped(ReplySender sender, RecordingReplySender recorder) {

        /**
         * @return 是否采集到回复
         */
        public boolean hasReply() {
            return recorder.hasReply();
        }

        /**
         * @return 采集到的回复摘要
         */
        public String collectedReply() {
            return recorder.collectedReply();
        }
    }
}
