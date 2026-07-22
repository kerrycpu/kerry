package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.llm.LlmService.ChatResult;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.ContextMemory.PendingImage;
import com.example.demo.agent.memory.VoiceReplyOptions;
import com.example.demo.service.reply.ReplyService;
import com.example.demo.service.speech.voice.VoiceProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * 消息主处理器——所有非命令文本、图片、语音的统一入口。
 *
 * <p>语音回复与 TTS：由 LLM 调用 voice_reply / voice_repeat 等 Tool 标记，
 * ChatHandler 在 LLM 返回后统一由 {@link ReplyService} 合成 MP3。</p>
 */
@Order(10)
@Slf4j
@Component
public class ChatHandler implements MessageHandler {

    private final LlmService llmService;
    private final LlmClient llmClient;
    private final ContextMemory contextMemory;
    private final ReplyService replyService;
    private final TaskScheduler taskScheduler;
    private final Clock clock;
    private final Duration imageWait;
    /** userId → (imageId → 超时任务) */
    private final Map<String, Map<UUID, ScheduledFuture<?>>> imageTimeouts = new ConcurrentHashMap<>();

    /**
     * 构造 ChatHandler，注入 LLM、记忆、回复与图片超时调度依赖。
     *
     * @param llmService    LLM 编排服务
     * @param llmClient     LLM HTTP 客户端（视觉识图）
     * @param contextMemory 会话与媒体暂存
     * @param replyService  统一回复出口
     * @param taskScheduler 图片超时任务调度器
     * @param clock         系统时钟
     * @param imageWait     纯图片暂存等待时长
     */
    public ChatHandler(LlmService llmService, LlmClient llmClient,
                       ContextMemory contextMemory, ReplyService replyService,
                       @Qualifier("agentTaskScheduler") TaskScheduler taskScheduler,
                       Clock clock,
                       @Value("${agent.image.wait:PT30S}") Duration imageWait) {
        this.llmService = llmService;
        this.llmClient = llmClient;
        this.contextMemory = contextMemory;
        this.replyService = replyService;
        this.taskScheduler = taskScheduler;
        this.clock = clock;
        this.imageWait = imageWait;
    }

    /**
     * 匹配所有非空消息（含图片/语音占位符）。
     *
     * @param text 用户消息文本
     * @return 非空且非空白时返回 true
     */
    @Override
    public boolean matches(String text) {
        return text != null && !text.isBlank();
    }

    /**
     * 处理文本、语音或图文消息，调用 LLM 并发送回复。
     *
     * @param ctx 消息上下文
     * @throws IOException 发送回复失败时抛出
     */
    @Override
    /** AgentDispatcher → 此方法：检测图片/语音 → 走视觉模型/ASR → 调 LlmService.chat() → ReplyService 回复 */
    public void handle(AgentContext ctx) throws IOException {
        String userId = ctx.getFromUserId();
        String userMessage = ctx.getContent();

        if (ctx.hasImage()) {
            onImage(ctx, userMessage);
            return;
        }

        if (ctx.hasVoice()) {
            contextMemory.savePendingMedia(userId, null, ctx.getVoiceBytes());
            contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.voiceInput());
        } else {
            contextMemory.clearPendingVoice(userId);
        }

        cancelAllImageTimeouts(userId);
        List<PendingImage> pendingImages = contextMemory.takeAllPendingImages(userId);

        String fullPrompt = buildPrompt(ctx, pendingImages, userMessage);
        ChatResult result = llmService.chat(userId, fullPrompt, null);
        String reply = result.success() ? result.content() : "AI 服务暂时不可用";
        sendReply(ctx, reply);
    }

    private String buildPrompt(AgentContext ctx, List<PendingImage> pendingImages, String userMessage) {
        if (!pendingImages.isEmpty()) {
            log.info("├─ [图文合并] {}张图 + 文字 → LLM", pendingImages.size());
            return buildImageQuestionPrompt(pendingImages, userMessage);
        }
        if (isMediaMessage(ctx)) {
            log.info("├─ [媒体消息] → LLM Tool Calling");
            return buildMediaPrompt(ctx, userMessage);
        }
        log.info("├─ [纯文字] → LLM");
        return userMessage;
    }

    private void sendReply(AgentContext ctx, String reply) throws IOException {
        String userId = ctx.getFromUserId();
        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions(userId);
        boolean preferVoice = opts != null && opts.preferVoice();
        Optional<VoiceProfile> voiceOverride = opts != null ? opts.voiceOverride() : Optional.empty();
        if (preferVoice) log.info("语音回复(Tool): voiceOverride={}", voiceOverride.map(VoiceProfile::describe).orElse("默认"));
        replyService.replyPreferringVoice(ctx, reply, preferVoice, voiceOverride);
        log.info("└─ 回复 {} 字 | 语音={}", reply.length(), preferVoice);
    }

    private void onImage(AgentContext ctx, String userMessage) throws IOException {
        String userId = ctx.getFromUserId();
        log.info("├─ [图片处理] {}KB", ctx.getImageBytes().length / 1024);

        ctx.reply("图片已收到，正在分析，请稍候");

        try {
            String visualDesc = llmClient.call(
                    "请用不超过100个中文字符描述图片，覆盖关键文字、主要物体和场景。",
                    ctx.getImageBytes()).content();
            log.info("├─ [视觉模型] 完成 | {}字", visualDesc.length());

            boolean pureImage = userMessage.isBlank() || "[图片消息]".equals(userMessage);
            if (pureImage) {
                PendingImage pending = contextMemory.savePendingImage(userId, visualDesc, ctx.getClient());
                scheduleImageTimeout(userId, pending);
                int waiting = contextMemory.countPendingImages(userId);
                ctx.reply("图片" + pending.sequence() + "分析完成，"
                        + imageWait.toSeconds() + "秒内可追问，超时将自动推送描述"
                        + (waiting > 1 ? "（当前还有 " + waiting + " 张待问）" : ""));
                log.info("└─ [图片暂存] 图片{} 等待追问 | 共{}张", pending.sequence(), waiting);
                return;
            }

            String fullPrompt = "用户发送了一张图片，视觉描述：\n"
                    + visualDesc + "\n\n用户问题：" + userMessage;
            ChatResult result = llmService.chat(userId, fullPrompt, null);
            String reply = result.success() ? result.content() : "AI 服务暂时不可用";
            sendReply(ctx, reply);
            log.info("└─ [图文当场回答] 回复 {} 字", reply.length());

        } catch (Exception e) {
            log.error("图片分析失败: {}", e.getMessage());
            ctx.reply("图片分析失败，请稍后再试");
        }
    }

    private void scheduleImageTimeout(String userId, PendingImage pending) {
        ScheduledFuture<?> future = taskScheduler.schedule(
                () -> onImageTimeout(userId, pending),
                clock.instant().plus(imageWait));
        imageTimeouts
                .computeIfAbsent(userId, k -> new ConcurrentHashMap<>())
                .put(pending.id(), future);
    }

    private void onImageTimeout(String userId, PendingImage expected) {
        removeTimeoutHandle(userId, expected.id());
        PendingImage pending = contextMemory.takePendingImage(userId, expected.id());
        if (pending == null) {
            log.info("├─ [图片超时] 图片{} 已被消费，跳过", expected.sequence());
            return;
        }

        log.info("├─ [图片超时] user={} 图片{}", userId, pending.sequence());
        try {
            pending.client().sendText(userId,
                    "【图" + pending.sequence() + "】分析结果\n" + pending.visualDesc());
        } catch (IOException e) {
            log.error("图片超时回复失败: {}", e.getMessage());
        }
    }

    private void cancelAllImageTimeouts(String userId) {
        Map<UUID, ScheduledFuture<?>> timeouts = imageTimeouts.remove(userId);
        if (timeouts == null) return;
        timeouts.values().forEach(future -> future.cancel(false));
    }

    private void removeTimeoutHandle(String userId, UUID imageId) {
        Map<UUID, ScheduledFuture<?>> timeouts = imageTimeouts.get(userId);
        if (timeouts == null) return;
        timeouts.remove(imageId);
        if (timeouts.isEmpty()) imageTimeouts.remove(userId);
    }

    private String buildImageQuestionPrompt(List<PendingImage> images, String userMessage) {
        if (images.size() == 1) {
            PendingImage image = images.get(0);
            return "用户发送了一张图片，视觉描述：\n"
                    + image.visualDesc() + "\n\n用户问题：" + userMessage;
        }
        StringBuilder sb = new StringBuilder("用户同时发送了").append(images.size()).append("张图片\n\n");
        for (PendingImage image : images) {
            sb.append("【图").append(image.sequence()).append("】\n")
                    .append(image.visualDesc()).append("\n\n");
        }
        sb.append("用户问题：").append(userMessage);
        return sb.toString();
    }

    private boolean isMediaMessage(AgentContext ctx) {
        return ctx.hasImage() || ctx.hasVoice();
    }

    private String buildMediaPrompt(AgentContext ctx, String userMessage) {
        StringBuilder sb = new StringBuilder();
        if (ctx.hasImage()) {
            sb.append("用户发送了一张图片，请先调用 describe_image(userId:")
                    .append(ctx.getFromUserId()).append(") 理解内容。");
        }
        if (ctx.hasVoice()) {
            sb.append("用户发送了语音，请先调用 speech_recognition(userId:")
                    .append(ctx.getFromUserId()).append(") 转文字。");
        }
        if (!userMessage.isBlank() && !"[图片消息]".equals(userMessage)
                && !"[语音消息]".equals(userMessage)) {
            sb.append("\n用户附带文字：").append(userMessage);
        }
        return sb.toString();
    }
}
