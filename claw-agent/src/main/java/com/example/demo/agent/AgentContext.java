package com.example.demo.agent;

import com.example.demo.agent.trace.AgentTraceRecorder;
import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.function.Supplier;

/**
 * 消息上下文：将 SDK 消息内容与回复能力捆绑为一个对象，Handler 只和它交互。
 */
@Getter
@Slf4j
public class AgentContext {

    private final String fromUserId;
    private final String content;
    private final ILinkClient client;
    private final ReplySender replySender;
    private final byte[] imageBytes;
    private final byte[] voiceBytes;
    private final int voiceEncodeType;
    private final int voiceSampleRate;
    /** 文件二进制数据，无文件时为 {@code null} */
    private final byte[] fileBytes;
    /** 文件名（含后缀，如 contract.pdf），无文件时为 {@code null} */
    private final String fileName;
    private final AgentTraceRecorder traceRecorder;
    private final Supplier<Boolean> hasPendingMessageChecker;

    public AgentContext(String fromUserId, String content, ILinkClient client,
                        byte[] imageBytes, byte[] voiceBytes,
                        int voiceEncodeType, int voiceSampleRate,
                        byte[] fileBytes, String fileName,
                        AgentTraceRecorder traceRecorder) {
        this(fromUserId, content, client, imageBytes, voiceBytes, voiceEncodeType, voiceSampleRate,
                fileBytes, fileName, traceRecorder, null);
    }

    public AgentContext(String fromUserId, String content, ILinkClient client,
                        byte[] imageBytes, byte[] voiceBytes,
                        int voiceEncodeType, int voiceSampleRate,
                        byte[] fileBytes, String fileName,
                        AgentTraceRecorder traceRecorder,
                        Supplier<Boolean> hasPendingMessageChecker) {
        this(fromUserId, content, client,
                client != null ? IlinkReplySender.from(client) : null,
                imageBytes, voiceBytes, voiceEncodeType, voiceSampleRate,
                fileBytes, fileName, traceRecorder, hasPendingMessageChecker);
    }

    /**
     * 完整构造：微信路径传 {@code client}，桌面路径传 {@code replySender}（{@code client} 可为 null）。
     */
    public AgentContext(String fromUserId, String content, ILinkClient client, ReplySender replySender,
                        byte[] imageBytes, byte[] voiceBytes,
                        int voiceEncodeType, int voiceSampleRate,
                        byte[] fileBytes, String fileName,
                        AgentTraceRecorder traceRecorder,
                        Supplier<Boolean> hasPendingMessageChecker) {
        this.fromUserId = fromUserId;
        this.content = content;
        this.client = client;
        this.replySender = replySender;
        this.imageBytes = imageBytes;
        this.voiceBytes = voiceBytes;
        this.voiceEncodeType = voiceEncodeType;
        this.voiceSampleRate = voiceSampleRate;
        this.fileBytes = fileBytes;
        this.fileName = fileName;
        this.traceRecorder = traceRecorder;
        this.hasPendingMessageChecker = hasPendingMessageChecker;
    }

    /**
     * @return 同用户是否仍有排队追加消息（回复前应跳过发送）
     */
    public boolean hasPendingMessage() {
        return hasPendingMessageChecker != null && Boolean.TRUE.equals(hasPendingMessageChecker.get());
    }

    public boolean hasImage() { return imageBytes != null && imageBytes.length > 0; }
    public boolean hasVoice() { return voiceBytes != null && voiceBytes.length > 0; }
    public boolean hasFile() { return fileBytes != null && fileBytes.length > 0; }

    public void reply(String text) throws IOException {
        long started = System.nanoTime();
        try {
            replySender.sendText(fromUserId, text);
        } finally {
            long replyMs = (System.nanoTime() - started) / 1_000_000;
            log.info("LATENCY stage=reply replyMs={} textLength={}",
                    replyMs, text == null ? 0 : text.length());
            if (traceRecorder != null && traceRecorder.isActive()) {
                traceRecorder.text("reply", text);
                traceRecorder.setFinalReply(text);
            }
        }
    }

}
