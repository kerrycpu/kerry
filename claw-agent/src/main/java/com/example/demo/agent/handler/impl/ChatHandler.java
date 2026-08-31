package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.CapabilityPrefsStore;
import com.example.demo.agent.capability.CapabilityIntentPolicy;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.handler.support.FileFlowService;
import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.llm.LlmService.ChatResult;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.memory.pending.PendingImage;
import com.example.demo.agent.memory.pending.VoiceReplyOptions;
import com.example.demo.agent.memory.longterm.LongTermMemoryExtractor;
import com.example.demo.agent.memory.longterm.RememberIntentDetector;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.example.demo.service.file.SupportedFileTypes;
import com.example.demo.service.reply.ReplyService;
import com.example.demo.service.speech.voice.VoiceProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

@Order(10)
@Slf4j
@Component
public class ChatHandler implements MessageHandler {

    private final LlmService llmService;
    private final MemoryService memoryService;
    private final ContextMemory contextMemory;
    private final ReplyService replyService;
    private final ImageFlowService imageFlowService;
    private final FileFlowService fileFlowService;
    private final int maxFileBytes;
    private final AgentTraceRecorder traceRecorder;
    private final LongTermMemoryExtractor longTermMemoryExtractor;
    private final Executor executor;
    private final CapabilityPrefsStore capabilityPrefsStore;

    public ChatHandler(LlmService llmService, MemoryService memoryService,
                       ContextMemory contextMemory,
                       ReplyService replyService, ImageFlowService imageFlowService,
                       FileFlowService fileFlowService,
                       AgentTraceRecorder traceRecorder,
                       @Value("${agent.file.max-bytes:10485760}") int maxFileBytes,
                       @Autowired(required = false) LongTermMemoryExtractor longTermMemoryExtractor,
                       @Qualifier("messageTaskExecutor") Executor executor,
                       CapabilityPrefsStore capabilityPrefsStore) {
        this.llmService = llmService;
        this.memoryService = memoryService;
        this.contextMemory = contextMemory;
        this.replyService = replyService;
        this.imageFlowService = imageFlowService;
        this.fileFlowService = fileFlowService;
        this.traceRecorder = traceRecorder;
        this.maxFileBytes = maxFileBytes;
        this.longTermMemoryExtractor = longTermMemoryExtractor;
        this.executor = executor;
        this.capabilityPrefsStore = capabilityPrefsStore;
    }

    @Override
    public boolean matches(String text) { return text != null && !text.isBlank(); }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        String userId = ctx.getFromUserId();
        if (ctx.getClient() != null) {
            contextMemory.bindReplyClient(userId, ctx.getClient());
        }
        try {
            handleMessage(ctx);
        } finally {
            if (ctx.getClient() != null) {
                contextMemory.unbindReplyClient(userId);
            }
        }
    }

    private void handleMessage(AgentContext ctx) throws IOException {
        String userId = ctx.getFromUserId();
        String userMessage = ctx.getContent();

        if (CapabilityIntentPolicy.shouldBlockDrawio(
                userMessage, capabilityPrefsStore.getDisabledTools(userId))) {
            traceRecorder.mark("capability-disabled-drawio");
            ctx.reply(CapabilityIntentPolicy.drawioDisabledResponse());
            return;
        }

        if (ctx.hasImage()) { onImage(ctx, userMessage); return; }

        if (ctx.hasFile()) {
            if (ctx.getFileBytes().length > maxFileBytes) {
                traceRecorder.mark("file_reject");
                ctx.reply("文件过大，最大支持 " + (maxFileBytes / 1024 / 1024) + "MB");
                return;
            }
            String fileName = ctx.getFileName();
            if (!SupportedFileTypes.isSupported(fileName)) {
                traceRecorder.text("file", fileName + " ✗");
                memoryService.append(userId, "[文件消息]",
                        "用户发送了一个不支持的文件：" + fileName);
                ctx.reply("暂不支持该格式，目前支持 " + SupportedFileTypes.supportedDescription());
                return;
            }
            contextMemory.savePendingFile(userId, ctx.getFileBytes(), fileName);
            // 异步入库到知识库（RAG）
            scheduleKnowledgeIngest(userId, fileName, ctx.getFileBytes());
            if (fileFlowService.isPureFileMessage(userMessage)) {
                traceRecorder.mark("file_wait");
                memoryService.append(userId, "[文件消息]",
                        "用户发送了一个文件：" + fileName + "（等待提问或超时总结）");
                ctx.reply("文件已收到，" + fileFlowService.fileWait().toSeconds()
                        + "秒内可提问，超时将自动总结");
                fileFlowService.scheduleTimeout(userId, ctx.getClient(), fileName, ctx.getFileBytes());
                return;
            }
        }

        if (ctx.hasVoice()) {
            contextMemory.savePendingVoice(userId, ctx.getVoiceBytes(),
                    ctx.getVoiceEncodeType(), ctx.getVoiceSampleRate());
            contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.voiceInput());
        } else {
            contextMemory.clearPendingVoice(userId);
        }

        fileFlowService.cancelTimeout(userId);
        imageFlowService.cancelAllTimeouts(userId);
        List<PendingImage> pendingImages = contextMemory.takeAllPendingImages(userId);

        String promptContent = buildPromptContent(ctx, pendingImages, userMessage);
        ChatResult result = llmService.chat(
                userId, userMessage, promptContent, textDeltaConsumer(ctx), thinkingDeltaConsumer(ctx));
        String reply = result.success() ? result.content() : "AI 服务暂时不可用";
        sendReply(ctx, reply);

        if (result.success() && RememberIntentDetector.matches(userMessage) && longTermMemoryExtractor != null) {
            longTermMemoryExtractor.extractAndRememberAsync(userId, userMessage);
        }

        if (!ctx.hasFile()) {
            contextMemory.clearPendingFile(userId);
        }
    }

    private void onImage(AgentContext ctx, String userMessage) throws IOException {
        String userId = ctx.getFromUserId();
        log.info("├─ [图片处理] {}KB", ctx.getImageBytes().length / 1024);
        traceRecorder.mark("image");
        ctx.reply("图片已收到，正在分析，请稍候");
        try {
            imageFlowService.cacheLastImageBytes(ctx.getFromUserId(), ctx.getImageBytes());
            String visualDesc = imageFlowService.analyzeImage(ctx.getImageBytes());
            log.info("├─ [视觉模型] 完成 | {}字", visualDesc.length());
            traceRecorder.text("vision", visualDesc);
            if (imageFlowService.isPureImageMessage(userMessage)) {
                traceRecorder.mark("image_wait");
                PendingImage pending = imageFlowService.storePureImage(userId, visualDesc);
                imageFlowService.scheduleTimeout(userId, pending, p -> {
                    try {
                        ctx.getReplySender().sendText(userId,
                                "【图" + p.sequence() + "】分析结果\n" + p.visualDesc());
                    } catch (IOException e) { log.error("图片超时回复失败: {}", e.getMessage()); }
                });
                int waiting = contextMemory.countPendingImages(userId);
                ctx.reply("图片" + pending.sequence() + "分析完成，" + imageFlowService.imageWait().toSeconds()
                        + "秒内可追问，超时将自动推送描述" + (waiting > 1 ? "（当前还有 " + waiting + " 张待问）" : ""));
                return;
            }
            String prompt = imageFlowService.buildCombinedPrompt(visualDesc, userMessage);
            traceRecorder.mark("image+text");
            ChatResult result = llmService.chat(
                    userId, userMessage, prompt, textDeltaConsumer(ctx), thinkingDeltaConsumer(ctx));
            String reply = result.success() ? result.content() : "AI 服务暂时不可用";
            sendReply(ctx, reply);
        } catch (Exception e) {
            log.error("图片分析失败: {}", e.getMessage());
            traceRecorder.fail("图片分析失败: " + e.getMessage());
            ctx.reply("图片分析失败，请稍后再试");
        }
    }

    private String buildPromptContent(AgentContext ctx, List<PendingImage> pendingImages, String userMessage) {
        if (!pendingImages.isEmpty()) {
            log.info("├─ [图文合并] {}张图 + 文字 → LLM", pendingImages.size());
            traceRecorder.mark("image+text");
            return imageFlowService.buildMultiImagePrompt(pendingImages, userMessage);
        }
        if (ctx.hasFile() || contextMemory.hasPendingFile(ctx.getFromUserId())) {
            log.info("├─ [文件消息] → LLM Tool Calling");
            traceRecorder.mark("file+text");
            String fileName = ctx.hasFile() ? ctx.getFileName() : contextMemory.getPendingFileName(ctx.getFromUserId());
            return fileFlowService.buildFilePrompt(fileName, userMessage);
        }
        if (ctx.hasVoice()) {
            log.info("├─ [媒体消息] → LLM Tool Calling");
            traceRecorder.mark("voice");
            return buildMediaPrompt(ctx, userMessage);
        }
        log.info("├─ [纯文字] → LLM");
        traceRecorder.mark("text");
        return userMessage;
    }

    /**
     * 桌面通道：把 LLM 文本增量接到 {@link com.example.demo.service.reply.ReplySender#sendTextDelta}。
     *
     * @param ctx 消息上下文
     * @return 增量回调；非流式通道为 null
     */
    private Consumer<String> textDeltaConsumer(AgentContext ctx) {
        if (ctx.getReplySender() == null || !ctx.getReplySender().supportsLiveTextStream()) {
            return null;
        }
        String userId = ctx.getFromUserId();
        return delta -> {
            try {
                ctx.getReplySender().sendTextDelta(userId, delta);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    /**
     * 桌面通道：思考/推理增量 → {@link com.example.demo.service.reply.ReplySender#sendThinkingDelta}。
     *
     * @param ctx 消息上下文
     * @return 思考增量回调；非流式通道为 null
     */
    private Consumer<String> thinkingDeltaConsumer(AgentContext ctx) {
        if (ctx.getReplySender() == null || !ctx.getReplySender().supportsLiveTextStream()) {
            return null;
        }
        String userId = ctx.getFromUserId();
        return delta -> {
            try {
                ctx.getReplySender().sendThinkingDelta(userId, delta);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private void sendReply(AgentContext ctx, String reply) throws IOException {
        if (ctx.hasPendingMessage()) {
            log.info("检测到用户追加，跳过本次回复 userId={}", ctx.getFromUserId());
            return;
        }
        String userId = ctx.getFromUserId();
        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions(userId);
        boolean preferVoice = opts != null && opts.preferVoice();
        Optional<VoiceProfile> voiceOverride = opts != null ? opts.voiceOverride() : Optional.empty();
        if (contextMemory.deferReplyIfOutboundInFlight(userId, reply, preferVoice, voiceOverride)) {
            return;
        }
        ContextMemory.OutboundFile outFile = contextMemory.takeOutboundFile(userId);
        if (outFile != null) {
            ctx.getReplySender().sendFile(userId, outFile.bytes(), outFile.fileName(), "文件");
            log.info("├─ [发送文件] {}KB file={}", outFile.bytes().length / 1024, outFile.fileName());
            traceRecorder.text("file", outFile.fileName());
        }

        List<byte[]> generatedImages = contextMemory.takeOutboundImages(userId);
        if (generatedImages != null) {
            for (int i = 0; i < generatedImages.size(); i++) {
                byte[] img = generatedImages.get(i);
                String filename = generatedImages.size() == 1 ? "generated.png" : "generated-" + (i + 1) + ".png";
                ctx.getReplySender().sendImage(userId, img, filename, "");
                log.info("├─ [发送图片] {}KB file={}", img.length / 1024, filename);
                traceRecorder.text("image", filename);
            }
        }
        replyService.replyPreferringVoice(
                userId, ctx.getReplySender(), reply, preferVoice, voiceOverride);
        log.info("└─ 回复 {} 字 | 语音={}", reply.length(), preferVoice);
    }

    private String buildMediaPrompt(AgentContext ctx, String userMessage) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户发送了语音，请先调用 speech_recognition(userId:")
                .append(ctx.getFromUserId()).append(") 转文字。");
        if (!userMessage.isBlank() && !"[语音消息]".equals(userMessage)) {
            sb.append("\n用户附带文字：").append(userMessage);
        }
        return sb.toString();
    }

    private void scheduleKnowledgeIngest(String userId, String fileName, byte[] fileBytes) {
        executor.execute(() -> {
            try {
                int count = memoryService.ingestDocument(fileName, fileBytes, userId);
                if (count > 0) {
                    log.info("知识库文档入库完成: {} userId={} chunks={}", fileName, userId, count);
                }
            } catch (Exception e) {
                log.error("知识库文档入库失败: {} userId={}", fileName, userId, e.getMessage());
            }
        });
    }
}
