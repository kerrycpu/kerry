package com.example.demo.agent.routing;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.routing.contributor.SkillRouteContributor;
import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 统一消息路由器：聚合各 {@link SkillRouteContributor} 做规则快路与 LLM 路由。
 */
@Slf4j
@Component
public class AgentMessageRouter {

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final List<SkillRouteContributor> contributors;

    /**
     * @param llmClient    LLM 客户端
     * @param objectMapper JSON 解析
     * @param contributors Skill 路由贡献者（按 @Order 排序）
     */
    public AgentMessageRouter(
            LlmClient llmClient,
            ObjectMapper objectMapper,
            List<SkillRouteContributor> contributors) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.contributors = contributors.stream()
                .sorted(Comparator.comparingInt(c -> {
                    Order order = c.getClass().getAnnotation(Order.class);
                    return order == null ? 100 : order.value();
                }))
                .toList();
    }

    /**
     * 对文字消息做统一路由决策。
     *
     * @param userId      用户 ID
     * @param userMessage 用户消息
     * @return 路由决策
     */
    public RouteDecision route(String userId, String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return RouteDecision.chat();
        }

        RouteContext ctx = buildContext(userId);
        String trimmed = userMessage.trim();

        // 任一 Skill 进行中：先尝试明显「继续当前流程」快路，其余交 LLM
        if (hasActiveSkillSession(ctx)) {
            Optional<RouteDecision> activeFast = tryActiveSessionContinueFastRoute(trimmed, ctx);
            if (activeFast.isPresent()) {
                log.info("Agent 进行中快路 userId={} ctx={} → route={}",
                        userId, ctx, activeFast.get().route());
                return activeFast.get();
            }
            return routeByLlm(userId, trimmed, ctx);
        }

        Optional<RouteDecision> fast = tryFastRoute(trimmed, ctx);
        if (fast.isPresent()) {
            log.info("Agent 规则路由 userId={} ctx={} → route={}",
                    userId, ctx, fast.get().route());
            return fast.get();
        }

        return routeByLlm(userId, trimmed, ctx);
    }

    /**
     * 进行中会话的明确续聊快路（如选店序号「1」），避免 LLM 误判到 Chat。
     *
     * @param userMessage 用户消息
     * @param ctx         路由上下文
     * @return 命中时返回 continue_* 决策
     */
    private static Optional<RouteDecision> tryActiveSessionContinueFastRoute(
            String userMessage, RouteContext ctx) {
        String mcdState = ctx.mcdSessionState();
        if (mcdState != null && McDonaldsIntent.isActiveFlowReply(userMessage, mcdState)) {
            return Optional.of(RouteDecision.continueMcdonalds());
        }
        String didiState = ctx.didiSessionState();
        if ("WAITING_CAR_TYPE".equals(didiState)
                && DidiIntent.parseCarType(userMessage).isPresent()) {
            return Optional.of(RouteDecision.continueDidi());
        }
        if (ctx.travelPending()) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private RouteDecision routeByLlm(String userId, String userMessage, RouteContext ctx) {
        String prompt = buildPrompt(userMessage, ctx);
        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp.content());
        log.info("Agent LLM 路由 userId={} ctx={} → {}", userId, ctx, json);

        try {
            return parseDecision(json);
        } catch (Exception e) {
            log.warn("Agent 路由解析失败，降级 Chat: {}", e.getMessage());
            return RouteDecision.chat();
        }
    }

    /**
     * 是否存在进行中的 Skill 会话（需 LLM 判断是否继续或换话题）。
     *
     * @param ctx 路由上下文
     * @return true 表示至少有一个 Skill 非 IDLE
     */
    private static boolean hasActiveSkillSession(RouteContext ctx) {
        if (ctx.travelPending()) {
            return true;
        }
        if (ctx.didiSessionState() != null && !"IDLE".equals(ctx.didiSessionState())) {
            return true;
        }
        String mcd = ctx.mcdSessionState();
        return mcd != null && !RouteContext.MCD_IDLE.equals(mcd) && !"DONE".equals(mcd);
    }

    private Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx) {
        for (SkillRouteContributor contributor : contributors) {
            Optional<RouteDecision> decision = contributor.tryFastRoute(userMessage, ctx);
            if (decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }

    private RouteContext buildContext(String userId) {
        SkillRouteContributor.RouteContextBuilder builder = new SkillRouteContributor.RouteContextBuilder();
        builder.userId(userId);
        for (SkillRouteContributor contributor : contributors) {
            contributor.enrichContext(userId, builder);
        }
        return builder.build();
    }

    private String buildPrompt(String userMessage, RouteContext ctx) {
        StringBuilder ctxSection = new StringBuilder("【当前上下文】\n");
        for (SkillRouteContributor contributor : contributors) {
            ctxSection.append(contributor.contextSection(ctx)).append('\n');
        }

        StringBuilder rules = new StringBuilder("【路由规则】\n");
        rules.append("- chat：普通问答，或与当前 Skill 无关的新话题；应 clear 无关 pending\n");
        for (SkillRouteContributor contributor : contributors) {
            rules.append(contributor.routingRulesSection()).append('\n');
        }
        rules.append("""
                【重要】当【当前上下文】中存在进行中的 Skill 时，你必须判断用户本条消息是在继续该流程，还是已换话题：
                - 继续当前流程 → continue_*（如 continue_mcdonalds、continue_didi）
                - 换话题 / 新任务 → chat 或对应新 Skill，并 clear 无关 session（clear_mcd_session / clear_didi_session / clear_travel_pending）
                - 例：麦当劳选餐中，用户说「可乐」→ continue_mcdonalds
                - 例：麦当劳选餐中，用户说「每天8点发新闻」→ chat, clear_mcd_session=true
                - 例：滴滴等选车型，用户说「查北京天气」→ chat, clear_didi_session=true
                - 例：滴滴等选车型，用户说「先点麦当劳」→ mcdonalds, clear_didi_session=false
                """);

        return """
                你是 Agent 消息路由器。根据【用户消息】和【当前会话上下文】决定走哪条处理链路。

                %s
                %s
                【用户消息】%s

                只返回 JSON：
                {"route":"chat|didi|continue_didi|travel|continue_travel|mcdonalds|continue_mcdonalds",
                "clear_travel_pending":false,"clear_didi_session":false,"clear_mcd_session":false,
                "didi_intent":"estimate|list_orders|cancel|query|select_car|none",
                "mcd_intent":"order|bind_coupons|points_redeem|bind_account|query_order|none",
                "origin":"","destination":"","city":"","order_id":""}"""
                .formatted(ctxSection, rules, userMessage);
    }

    private RouteDecision parseDecision(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        AgentRoute route = parseRoute(textOrEmpty(root, "route"));
        boolean clearTravel = root.path("clear_travel_pending").asBoolean(false);
        boolean clearDidi = root.path("clear_didi_session").asBoolean(false);
        boolean clearMcd = root.path("clear_mcd_session").asBoolean(false);
        DidiIntent.Type didiIntent = parseDidiIntent(textOrEmpty(root, "didi_intent"));
        com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type mcdIntent =
                parseMcdIntent(textOrEmpty(root, "mcd_intent"));
        return new RouteDecision(
                route,
                clearTravel,
                clearDidi,
                clearMcd,
                didiIntent,
                mcdIntent,
                textOrEmpty(root, "origin"),
                textOrEmpty(root, "destination"),
                textOrEmpty(root, "city"),
                textOrEmpty(root, "order_id"));
    }

    private static AgentRoute parseRoute(String raw) {
        if (raw == null || raw.isBlank()) {
            return AgentRoute.CHAT;
        }
        return switch (raw.toLowerCase()) {
            case "didi" -> AgentRoute.DIDI;
            case "continue_didi" -> AgentRoute.CONTINUE_DIDI;
            case "travel" -> AgentRoute.TRAVEL;
            case "continue_travel" -> AgentRoute.CONTINUE_TRAVEL;
            case "mcdonalds" -> AgentRoute.MCDONALDS;
            case "continue_mcdonalds" -> AgentRoute.CONTINUE_MCDONALDS;
            default -> AgentRoute.CHAT;
        };
    }

    private static DidiIntent.Type parseDidiIntent(String raw) {
        if (raw == null || raw.isBlank() || "none".equalsIgnoreCase(raw)) {
            return null;
        }
        return switch (raw.toLowerCase()) {
            case "estimate" -> DidiIntent.Type.ESTIMATE;
            case "list_orders" -> DidiIntent.Type.LIST_ORDERS;
            case "query" -> DidiIntent.Type.QUERY;
            case "cancel" -> DidiIntent.Type.CANCEL;
            case "select_car" -> DidiIntent.Type.SELECT_CAR;
            default -> null;
        };
    }

    private static com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type parseMcdIntent(String raw) {
        if (raw == null || raw.isBlank() || "none".equalsIgnoreCase(raw)) {
            return null;
        }
        return switch (raw.toLowerCase()) {
            case "order" -> com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type.ORDER;
            case "bind_coupons" -> com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type.BIND_COUPONS;
            case "points_redeem" -> com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type.POINTS_REDEEM;
            case "bind_account" -> com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type.BIND_ACCOUNT;
            case "query_order" -> com.example.demo.agent.skill.mcdonalds.McDonaldsIntent.Type.QUERY_ORDER;
            default -> null;
        };
    }

    private static String textOrEmpty(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node != null && node.isTextual()) {
            return node.asText("").trim();
        }
        return "";
    }

    private static String extractJson(String llmOutput) {
        if (llmOutput == null) {
            return "{}";
        }
        int start = llmOutput.indexOf('{');
        int end = llmOutput.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return llmOutput.substring(start, end + 1).trim();
        }
        return "{}";
    }
}
