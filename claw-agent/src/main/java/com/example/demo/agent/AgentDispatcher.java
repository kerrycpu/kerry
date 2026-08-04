package com.example.demo.agent;

import com.example.demo.agent.extraction.MessageExtractor;
import com.example.demo.agent.extraction.MessageExtractor.ExtractedMessage;
import com.example.demo.agent.extraction.MessageExtractor.VoiceInfo;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.handler.impl.ChatHandler;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsBindOtpStore;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.AgentMessageRouter;
import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.AgentSuspendStack;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.RecordingReplySender;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.contributor.SkillRouteContributor;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.travel.TravelTaskStore;
import com.example.demo.agent.skill.culture.CultureTaskStore;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Agent 调度中心。
 *
 * Agent 调度入口：从 SDK 提取消息 → 生成 displayText → 组装 AgentContext → 遍历 Handler 责任链匹配执行。
 *
 * <ol>
 *   <li>调用 {@link MessageExtractor} 提取文字/图片/语音</li>
 *   <li>生成 displayText（供 Handler 匹配）</li>
 *   <li>组装 {@link AgentContext}</li>
 *   <li>精准命令 Handler（非 ChatHandler）优先匹配</li>
 *   <li>统一路由 Skill；未接管则 ChatHandler 兜底</li>
 * </ol>
 *
 * <p>Handler 按 {@code @Order} 升序排列；命令 Handler 必须在 Skill 之前，
 * 避免「绑定 &lt;ticket&gt;」被麦当劳等 Skill 误吃。</p>
 */
@Slf4j
@Component
public class AgentDispatcher {

    private final MessageExtractor messageExtractor;
    /** Spring 自动收集所有 MessageHandler 实现，按 {@code @Order} 排序 */
    private final List<MessageHandler> handlers;
    private final AgentTraceRecorder traceRecorder;
    private final AgentMessageRouter messageRouter;
    private final List<SkillRouteContributor> routeContributors;
    private final DidiSkillExecutor didiSkillExecutor;
    private final SkillExecutor skillExecutor;
    private final DidiRideSessionStore didiRideSessionStore;
    private final McDonaldsSessionStore mcdSessionStore;
    private final McDonaldsUserBindingStore mcdBindingStore;
    private final McDonaldsBindOtpStore mcdBindOtpStore;
    private final AgentSuspendStack suspendStack;
    private final ContextMemory contextMemory;
    private final MemoryService memoryService;
    private final TravelTaskStore travelTaskStore;
    private final CultureTaskStore cultureTaskStore;

    public AgentDispatcher(MessageExtractor messageExtractor,
                           List<MessageHandler> handlers,
                           AgentTraceRecorder traceRecorder,
                           AgentMessageRouter messageRouter,
                           List<SkillRouteContributor> routeContributors,
                           DidiSkillExecutor didiSkillExecutor,
                           SkillExecutor skillExecutor,
                           DidiRideSessionStore didiRideSessionStore,
                           McDonaldsSessionStore mcdSessionStore,
                           McDonaldsUserBindingStore mcdBindingStore,
                           McDonaldsBindOtpStore mcdBindOtpStore,
                           AgentSuspendStack suspendStack,
                           ContextMemory contextMemory,
                           MemoryService memoryService,
                           TravelTaskStore travelTaskStore,
                           CultureTaskStore cultureTaskStore) {
        this.messageExtractor = messageExtractor;
        this.handlers = handlers;
        this.traceRecorder = traceRecorder;
        this.messageRouter = messageRouter;
        this.routeContributors = routeContributors;
        this.didiSkillExecutor = didiSkillExecutor;
        this.skillExecutor = skillExecutor;
        this.didiRideSessionStore = didiRideSessionStore;
        this.mcdSessionStore = mcdSessionStore;
        this.mcdBindingStore = mcdBindingStore;
        this.mcdBindOtpStore = mcdBindOtpStore;
        this.suspendStack = suspendStack;
        this.contextMemory = contextMemory;
        this.memoryService = memoryService;
        this.travelTaskStore = travelTaskStore;
        this.cultureTaskStore = cultureTaskStore;
    }

    /**
     * SDK 消息入口。
     *
     * @param msg    SDK 封装的消息对象
     * @param client iLink 客户端（用于回复）
     * @throws IOException 提取或分发过程中 IO 失败时抛出
     */
    /** IlinkService → MessageProcessingService → 此方法：提取消息 → 责任链匹配 Handler → 执行 */
    public void dispatch(WeixinMessage msg, ILinkClient client) throws IOException {
        // 1. 提取消息内容
        ExtractedMessage extracted = messageExtractor.extract(msg, client);
        String text = extracted.text();
        byte[] imageBytes = extracted.imageBytes();
        VoiceInfo voiceInfo = extracted.voiceInfo();
        MessageExtractor.FileInfo fileInfo = extracted.fileInfo();

        // 2. 微信自带语音识别结果直接当文字，省 ASR 调用
        if (voiceInfo != null && voiceInfo.preRecognizedText() != null) {
            text = (text != null && !text.isBlank())
                    ? text + " " + voiceInfo.preRecognizedText()
                    : voiceInfo.preRecognizedText();
            voiceInfo = null;
        }

        // 3. 全部空则跳过
        byte[] voiceBytes = voiceInfo != null ? voiceInfo.bytes() : null;
        byte[] fileBytes = fileInfo != null ? fileInfo.bytes() : null;
        String fileName = fileInfo != null ? fileInfo.fileName() : null;
        if ((text == null || text.isBlank()) && imageBytes == null
                && voiceBytes == null && fileBytes == null) {
            log.info("空消息，跳过。发送人: {}", msg.getFrom_user_id());
            return;
        }

        // 4. 生成展示文本：有文字用文字，无文字用占位符让 Handler 能匹配
        String displayText;
        if (text != null && !text.isBlank()) {
            displayText = text;
        } else if (imageBytes != null) {
            displayText = "[图片消息]";
        } else if (voiceBytes != null) {
            displayText = "[语音消息]";
        } else {
            displayText = "[文件消息]";
        }

        // 5. 组装上下文
        int encodeType = voiceInfo != null ? voiceInfo.encodeType() : 0;
        int sampleRate = voiceInfo != null ? voiceInfo.sampleRate() : 8000;
        String messageType = resolveMessageType(text, imageBytes, voiceBytes, fileBytes);
        traceRecorder.begin(msg.getFrom_user_id(), displayText, messageType);

        AgentContext ctx = new AgentContext(msg.getFrom_user_id(), displayText, client,
                imageBytes, voiceBytes, encodeType, sampleRate, fileBytes, fileName, traceRecorder,
                PendingMessageCheck.get());

        try {
            // 6. 精准命令 Handler（help / 绑定桌面 / status…）必须先于 Skill 路由，
            //    否则「绑定 xxxx」会被麦当劳绑定流程抢走。
            if (tryDispatchHandlers(ctx, displayText, false)) {
                return;
            }

            // 7. 统一 LLM 路由 → Skill（仅文字消息）
            if (text != null && imageBytes == null && fileBytes == null) {
                try {
                    RouteDecision decision = messageRouter.route(ctx.getFromUserId(), text);
                    ReplySender skillSender = IlinkReplySender.from(client);
                    maybeAnnounceReplacedFlow(ctx.getFromUserId(), decision, skillSender);
                    applyClearFlags(ctx.getFromUserId(), decision);

                    if (dispatchRoutedSkill(ctx.getFromUserId(), text, skillSender, decision)) {
                        return;
                    }
                } catch (Exception e) {
                    log.error("统一路由失败，尝试规则兜底: {}", e.getMessage());
                    try {
                        if (didiSkillExecutor.tryHandleRuleBased(ctx.getFromUserId(), text,
                                IlinkReplySender.from(client))) {
                            log.info("DidiSkill 规则兜底已接管 userId={}", ctx.getFromUserId());
                            memoryService.appendSkillTurn(ctx.getFromUserId(), "滴滴打车", text,
                                    "(Skill 已回复，详见上条微信消息)");
                            traceRecorder.mark("didi-skill-fallback");
                            return;
                        }
                    } catch (IOException ioEx) {
                        log.error("DidiSkill 规则兜底失败: {}", ioEx.getMessage());
                    }
                }
            }

            // 8. ChatHandler 兜底
            tryDispatchHandlers(ctx, displayText, true);
        } finally {
            traceRecorder.finish();
        }
    }

    /**
     * 按责任链执行 Handler。
     *
     * @param ctx           上下文
     * @param displayText   用于 matches 的展示文本
     * @param chatHandlerOnly true 时只跑 {@link ChatHandler}；false 时跳过 ChatHandler
     * @return 是否已有 Handler 处理并结束
     */
    private boolean tryDispatchHandlers(AgentContext ctx, String displayText, boolean chatHandlerOnly) {
        for (MessageHandler handler : handlers) {
            boolean isChat = handler instanceof ChatHandler;
            if (chatHandlerOnly != isChat) {
                continue;
            }
            if (!handler.matches(displayText)) {
                continue;
            }
            long started = System.nanoTime();
            traceRecorder.setHandler(handler.getClass().getSimpleName());
            try {
                handler.handle(ctx);
            } catch (Exception e) {
                log.error("handler 处理失败: {}", e.getMessage(), e);
                traceRecorder.fail(e.getMessage());
                try {
                    ctx.reply("处理失败，请稍后重试");
                } catch (Exception replyEx) {
                    log.error("失败提示发送失败: {}", replyEx.getMessage());
                }
            } finally {
                log.info("LATENCY stage=handler handler={} handlerMs={}",
                        handler.getClass().getSimpleName(),
                        (System.nanoTime() - started) / 1_000_000);
            }
            return true;
        }
        return false;
    }

    private static String resolveMessageType(String text, byte[] imageBytes,
                                             byte[] voiceBytes, byte[] fileBytes) {
        boolean hasText = text != null && !text.isBlank()
                && !"[图片消息]".equals(text) && !"[语音消息]".equals(text) && !"[文件消息]".equals(text);
        boolean hasImage = imageBytes != null && imageBytes.length > 0;
        boolean hasVoice = voiceBytes != null && voiceBytes.length > 0;
        boolean hasFile = fileBytes != null && fileBytes.length > 0;
        int kinds = (hasText ? 1 : 0) + (hasImage ? 1 : 0) + (hasVoice ? 1 : 0) + (hasFile ? 1 : 0);
        if (kinds > 1) {
            return "mixed";
        }
        if (hasImage) {
            return "image";
        }
        if (hasVoice) {
            return "voice";
        }
        if (hasFile) {
            return "file";
        }
        return "text";
    }

    /**
     * 同 Skill 静默替换新开时，先提示用户上一单已结束。
     *
     * @param userId   用户 ID
     * @param decision 路由决策
     * @param sender   回复出口
     */
    private void maybeAnnounceReplacedFlow(String userId, RouteDecision decision, ReplySender sender) {
        if (decision == null || sender == null) {
            return;
        }
        RouteDecision safe = AgentMessageRouter.sanitizeClearFlags(decision);
        boolean replaced =
                (safe.clearDidiSession() && safe.route() == AgentRoute.DIDI)
                        || (safe.clearMcdSession() && safe.route() == AgentRoute.MCDONALDS)
                        || (safe.clearTravelPending() && safe.route() == AgentRoute.TRAVEL);
        if (!replaced) {
            return;
        }
        try {
            sender.sendText(userId, "已结束上一单，按你的新需求开始。");
        } catch (IOException e) {
            log.warn("新开提示发送失败 userId={}: {}", userId, e.getMessage());
        }
    }

    /**
     * 按路由决策清除 Skill 会话；SSO：continue_* 不得清自己（Router 已 sanitize，此处再兜底）。
     *
     * @param userId   用户 ID
     * @param decision 路由决策
     */
    private void applyClearFlags(String userId, RouteDecision decision) {
        RouteDecision safe = AgentMessageRouter.sanitizeClearFlags(decision);
        if (safe.clearTravelPending()) {
            skillExecutor.clearPending(userId);
            travelTaskStore.clear(userId);
            log.info("已清除旅游 Skill pending userId={}", userId);
        }
        if (safe.clearDidiSession()) {
            didiRideSessionStore.clear(userId);
            contextMemory.clearPendingDidiRide(userId);
            contextMemory.clearPendingDidiLocation(userId);
            log.info("已清除滴滴 Skill 会话 userId={}", userId);
        }
        if (safe.clearMcdSession()) {
            mcdSessionStore.clear(userId);
            log.info("已清除麦当劳 Skill 会话 userId={}", userId);
        }
        // 新开出行/打车/点餐时结束非遗探索任务，避免串台
        if (safe.route() == AgentRoute.TRAVEL
                || safe.route() == AgentRoute.DIDI
                || safe.route() == AgentRoute.MCDONALDS) {
            cultureTaskStore.clear(userId);
        }
    }

    /**
     * 桌面/HTTP 文字入口：路由 + Handler，回复走 {@link ReplySender}。
     *
     * @param userId 用户 ID（桌面端为扫码绑定后的 wechatUserId）
     * @param text   用户文字
     * @param sender 流式或一次性回复出口
     * @throws IOException 分发或回复失败时抛出
     */
    public void dispatchText(String userId, String text, ReplySender sender) throws IOException {
        if (text == null || text.isBlank()) {
            return;
        }
        traceRecorder.begin(userId, text, "text");
        AgentContext ctx = new AgentContext(userId, text, null, sender,
                null, null, 0, 0, null, null, traceRecorder, null);
        try {
            try {
                RouteDecision decision = messageRouter.route(userId, text);
                maybeAnnounceReplacedFlow(userId, decision, sender);
                applyClearFlags(userId, decision);
                if (dispatchRoutedSkill(userId, text, sender, decision)) {
                    return;
                }
            } catch (Exception e) {
                log.error("桌面统一路由失败，尝试规则兜底: {}", e.getMessage());
                try {
                    if (didiSkillExecutor.tryHandleRuleBased(userId, text, sender)) {
                        log.info("DidiSkill 规则兜底已接管 userId={}", userId);
                        memoryService.appendSkillTurn(userId, "滴滴打车", text,
                                "(Skill 已回复，详见上条消息)");
                        traceRecorder.mark("didi-skill-fallback");
                        return;
                    }
                } catch (IOException ioEx) {
                    log.error("DidiSkill 规则兜底失败: {}", ioEx.getMessage());
                }
            }
            for (MessageHandler handler : handlers) {
                if (handler.matches(text)) {
                    long started = System.nanoTime();
                    traceRecorder.setHandler(handler.getClass().getSimpleName());
                    try {
                        handler.handle(ctx);
                    } catch (Exception e) {
                        log.error("handler 处理失败: {}", e.getMessage(), e);
                        traceRecorder.fail(e.getMessage());
                        ctx.reply("处理失败，请稍后重试");
                    } finally {
                        log.info("LATENCY stage=handler handler={} handlerMs={}",
                                handler.getClass().getSimpleName(),
                                (System.nanoTime() - started) / 1_000_000);
                    }
                    return;
                }
            }
        } finally {
            traceRecorder.finish();
        }
    }

    private boolean dispatchRoutedSkill(String userId, String text, ReplySender sender,
                                        RouteDecision decision) throws IOException {
        if (decision.route() == AgentRoute.CHAT) {
            return false;
        }
        RecordingReplySender.Wrapped wrapped = RecordingReplySender.wrap(sender);
        String skillLabel = skillLabelFor(decision.route());
        for (SkillRouteContributor contributor : routeContributors) {
            if (contributor.dispatch(userId, text, wrapped.sender(), decision)) {
                if (wrapped.hasReply()) {
                    memoryService.appendSkillTurn(userId, skillLabel, text, wrapped.collectedReply());
                }
                String mark = switch (decision.route()) {
                    case MCDONALDS, CONTINUE_MCDONALDS -> "mcd-skill";
                    case DIDI, CONTINUE_DIDI -> "didi-skill";
                    case TRAVEL, CONTINUE_TRAVEL -> "skill";
                    case CULTURE, CONTINUE_CULTURE -> "culture-skill";
                    default -> "skill-route";
                };
                traceRecorder.mark(mark);
                log.info("Skill 路由已处理 userId={} route={}", userId, decision.route());
                return true;
            }
        }
        return false;
    }

    private static String skillLabelFor(AgentRoute route) {
        return switch (route) {
            case MCDONALDS, CONTINUE_MCDONALDS -> "麦当劳";
            case DIDI, CONTINUE_DIDI -> "滴滴打车";
            case TRAVEL, CONTINUE_TRAVEL -> "出行规划";
            case CULTURE, CONTINUE_CULTURE -> "非遗文化";
            default -> "Skill";
        };
    }
}
