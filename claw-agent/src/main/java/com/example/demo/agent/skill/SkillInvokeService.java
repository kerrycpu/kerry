package com.example.demo.agent.skill;

import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.agent.RecordingReplySender;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.routing.SkillSessionOwnership;
import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.didi.DidiRideSession;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor;
import com.example.demo.agent.skill.travel.TravelTaskStore;
import com.example.demo.agent.skill.culture.CultureTaskStore;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * 从 Chat Tool 启动多轮 Skill 工作流。
 *
 * <p>与 {@link com.example.demo.agent.routing.AgentMessageRouter} 路由入口共用同一套 Skill 执行器，
 * 供 LLM 在 Chat 链路中显式调用 {@code skill_invoke}。</p>
 */
@Slf4j
@Service
public class SkillInvokeService {

    private final ContextMemory contextMemory;
    private final MemoryService memoryService;
    private final McDonaldsSkillExecutor mcdSkillExecutor;
    private final DidiSkillExecutor didiSkillExecutor;
    private final SkillExecutor travelSkillExecutor;
    private final McDonaldsSessionStore mcdSessionStore;
    private final DidiRideSessionStore didiSessionStore;
    private final TravelTaskStore travelTaskStore;
    private final CultureTaskStore cultureTaskStore;

    /**
     * @param contextMemory       会话暂存（含 iLink 客户端绑定）
     * @param memoryService       短期记忆
     * @param mcdSkillExecutor    麦当劳 Skill
     * @param didiSkillExecutor   滴滴 Skill
     * @param travelSkillExecutor 出行 Skill
     * @param mcdSessionStore     麦当劳会话
     * @param didiSessionStore    滴滴会话
     * @param travelTaskStore     Travel Capability 任务
     * @param cultureTaskStore    Culture Capability 任务
     */
    public SkillInvokeService(ContextMemory contextMemory,
                              MemoryService memoryService,
                              McDonaldsSkillExecutor mcdSkillExecutor,
                              DidiSkillExecutor didiSkillExecutor,
                              SkillExecutor travelSkillExecutor,
                              McDonaldsSessionStore mcdSessionStore,
                              DidiRideSessionStore didiSessionStore,
                              TravelTaskStore travelTaskStore,
                              CultureTaskStore cultureTaskStore) {
        this.contextMemory = contextMemory;
        this.memoryService = memoryService;
        this.mcdSkillExecutor = mcdSkillExecutor;
        this.didiSkillExecutor = didiSkillExecutor;
        this.travelSkillExecutor = travelSkillExecutor;
        this.mcdSessionStore = mcdSessionStore;
        this.didiSessionStore = didiSessionStore;
        this.travelTaskStore = travelTaskStore;
        this.cultureTaskStore = cultureTaskStore;
    }

    /**
     * 启动或继续 Skill，并向用户发送引导消息。
     *
     * @param userId      用户 ID
     * @param userMessage 用户原始消息（写入短期记忆）
     * @param skill       skill 名称：mcdonalds / didi / travel
     * @param action      子动作
     * @return 工具结果文本（含已向用户发送的内容摘要）
     */
    public String invoke(String userId, String userMessage, String skill, String action) {
        ILinkClient client = contextMemory.getReplyClient(userId);
        if (client == null) {
            return "错误：当前无法启动 Skill（缺少对话上下文）";
        }
        String normalizedSkill = normalize(skill);
        String normalizedAction = normalize(action);
        if (normalizedSkill.isBlank() || normalizedAction.isBlank()) {
            return "错误：缺少 skill 或 action 参数";
        }

        // SSO：同 Skill 进行中时，开新单 action 转为 continue，禁止空文本「帮我叫滴滴」重开
        if (isStartAction(normalizedSkill, normalizedAction) && isSameSkillActive(userId, normalizedSkill)) {
            if (userMessage == null || userMessage.isBlank()) {
                return "错误：当前有进行中的 " + skillLabel(normalizedSkill)
                        + " 流程。请用 action=continue 并传用户原文，或先让用户取消当前流程。";
            }
            normalizedAction = "continue";
        }

        RecordingReplySender.Wrapped wrapped = RecordingReplySender.wrap(client);
        ReplySender sender = wrapped.sender();
        String triggerMessage = userMessage == null || userMessage.isBlank()
                ? defaultTriggerMessage(normalizedSkill, normalizedAction)
                : userMessage;

        try {
            boolean handled = switch (normalizedSkill) {
                case "mcdonalds" -> invokeMcDonalds(userId, triggerMessage, normalizedAction, sender);
                case "didi" -> invokeDidi(userId, triggerMessage, normalizedAction, sender);
                case "travel" -> invokeTravel(userId, triggerMessage, normalizedAction, sender);
                default -> false;
            };
            if (!handled) {
                return "错误：Skill 未处理 skill=" + normalizedSkill + " action=" + normalizedAction;
            }
            String skillLabel = skillLabel(normalizedSkill);
            if (wrapped.hasReply()) {
                memoryService.appendSkillTurn(userId, skillLabel, triggerMessage, wrapped.collectedReply());
            }
            String sent = wrapped.hasReply() ? wrapped.collectedReply() : "（已向用户发送 Skill 引导，详见微信消息）";
            return """
                    Skill 已执行（%s / %s）。
                    已向用户发送：
                    %s
                    请用一句话确认即可，勿重复引导步骤；后续多轮由 Skill 接管，用户直接回复引导内容。""".formatted(
                    normalizedSkill, normalizedAction, sent);
        } catch (IOException e) {
            log.error("Skill 调用失败 userId={} skill={} action={}: {}", userId, skill, action, e.getMessage());
            return "错误：Skill 执行失败：" + e.getMessage();
        }
    }

    private boolean invokeMcDonalds(String userId, String message, String action, ReplySender sender)
            throws IOException {
        return switch (action) {
            case "continue" -> mcdSkillExecutor.handleActiveSession(userId, message, sender);
            case "bind" -> mcdSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.mcdonalds(McDonaldsIntent.Type.BIND_ACCOUNT));
            case "order" -> mcdSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.mcdonalds(McDonaldsIntent.Type.ORDER));
            case "coupons" -> mcdSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.mcdonalds(McDonaldsIntent.Type.BIND_COUPONS));
            case "points" -> mcdSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.mcdonalds(McDonaldsIntent.Type.POINTS_REDEEM));
            case "query_order" -> mcdSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.mcdonalds(McDonaldsIntent.Type.QUERY_ORDER));
            default -> false;
        };
    }

    private boolean invokeDidi(String userId, String message, String action, ReplySender sender)
            throws IOException {
        return switch (action) {
            case "continue" -> didiSkillExecutor.handleActiveSession(userId, message, sender);
            case "estimate" -> didiSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.didi(DidiIntent.Type.ESTIMATE));
            case "query_order", "list_orders" -> didiSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.didi(DidiIntent.Type.LIST_ORDERS));
            case "cancel" -> didiSkillExecutor.handleRouted(
                    userId, message, sender, RouteDecision.didi(DidiIntent.Type.CANCEL));
            default -> false;
        };
    }

    private boolean invokeTravel(String userId, String message, String action, ReplySender sender)
            throws IOException {
        return switch (action) {
            case "continue" -> travelSkillExecutor.continuePending(userId, message, sender);
            case "plan" -> travelSkillExecutor.startTravel(userId, message, sender);
            default -> false;
        };
    }

    /**
     * 供 {@link com.example.demo.agent.tool.impl.ToolListTool} 输出的 Skill 能力说明。
     *
     * @return 可读目录
     */
    public static String catalogText() {
        return """
                可执行 Skill（多轮工作流，请用 skill_invoke 启动；只读查询仍用对应 query Tool）：
                - mcdonalds：bind=绑定账号 | order=点餐 | coupons=领券 | points=积分兑换 | query_order=查/取消订单 | continue=继续进行中流程
                - didi：estimate=估价叫车 | list_orders=我的订单 | cancel=取消订单 | continue=继续选车型/确认等
                - travel：plan=出行规划 | continue=继续回答追问
                """;
    }

    /**
     * 当前用户是否有进行中的 Skill 会话（供 Tool 过滤）。
     *
     * @param userId 用户 ID
     * @return true 表示存在活跃 Skill
     */
    public boolean hasActiveSkillSession(String userId) {
        boolean mcdActive = mcdSessionStore.get(userId)
                .map(s -> SkillSessionOwnership.isMcdActive(s.state().name()))
                .orElse(false);
        boolean didiActive = didiSessionStore.get(userId)
                .map(s -> SkillSessionOwnership.isDidiActive(s.state()))
                .orElse(false);
        boolean travelPending = travelSkillExecutor.getPendingSnapshot(userId).isPresent()
                || travelTaskStore.hasActive(userId);
        boolean culturePending = cultureTaskStore.hasActive(userId);
        return mcdActive || didiActive || travelPending || culturePending;
    }

    /**
     * 指定 Skill 是否进行中。
     *
     * @param userId 用户 ID
     * @param skill  归一化 skill 名
     * @return true 表示该 Skill 进行中
     */
    private boolean isSameSkillActive(String userId, String skill) {
        return switch (skill) {
            case "didi" -> didiSessionStore.get(userId)
                    .map(s -> SkillSessionOwnership.isDidiActive(s.state()))
                    .orElse(false);
            case "mcdonalds" -> mcdSessionStore.get(userId)
                    .map(s -> SkillSessionOwnership.isMcdActive(s.state().name()))
                    .orElse(false);
            case "travel" -> travelSkillExecutor.getPendingSnapshot(userId).isPresent()
                    || travelTaskStore.hasActive(userId);
            case "culture" -> cultureTaskStore.hasActive(userId);
            default -> false;
        };
    }

    private static boolean isStartAction(String skill, String action) {
        if ("continue".equals(action)) {
            return false;
        }
        return switch (skill) {
            case "didi" -> "estimate".equals(action);
            case "mcdonalds" -> Set.of("bind", "order", "coupons", "points").contains(action);
            case "travel" -> "plan".equals(action);
            default -> false;
        };
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String skillLabel(String skill) {
        return switch (skill) {
            case "mcdonalds" -> "麦当劳";
            case "didi" -> "滴滴打车";
            case "travel" -> "出行规划";
            default -> "Skill";
        };
    }

    private static String defaultTriggerMessage(String skill, String action) {
        return switch (skill + ":" + action) {
            case "mcdonalds:bind" -> "绑定麦当劳";
            case "mcdonalds:order" -> "帮我点麦当劳";
            case "mcdonalds:coupons" -> "帮我领麦当劳券";
            case "mcdonalds:points" -> "麦当劳积分兑换";
            case "mcdonalds:query_order" -> "我的麦当劳订单";
            case "didi:estimate" -> "帮我叫滴滴";
            case "didi:list_orders" -> "我的滴滴订单";
            case "didi:cancel" -> "取消滴滴订单";
            case "travel:plan" -> "帮我规划出行";
            default -> "继续";
        };
    }
}
