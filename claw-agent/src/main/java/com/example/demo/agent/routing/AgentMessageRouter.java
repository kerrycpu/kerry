package com.example.demo.agent.routing;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.routing.contributor.SkillRouteContributor;
import com.example.demo.agent.skill.didi.DidiIntent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 统一消息路由器：LLM-First 裁决 Skill 轮次（方案 B）。
 *
 * <p>有进行中会话时：仅硬格式（手机号/OTP/Token）可规则 CONTINUE，其余一律带 Step Card 交 LLM。
 * 无进行中会话时：保留 IDLE {@code tryFastRoute} ENTER，再 LLM。</p>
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
        List<SkillRouteContributor> sorted = new ArrayList<>(contributors);
        AnnotationAwareOrderComparator.sort(sorted);
        this.contributors = List.copyOf(sorted);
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

        if (SkillSessionOwnership.hasActiveSkillSession(ctx)) {
            Optional<RouteDecision> hardFormat = tryHardFormatContinue(trimmed, ctx);
            if (hardFormat.isPresent()) {
                log.info("Agent 硬格式快路 userId={} ctx={} → route={}",
                        userId, ctx, hardFormat.get().route());
                return sanitizeClearFlags(hardFormat.get());
            }
            return sanitizeClearFlags(routeByLlm(userId, trimmed, ctx));
        }

        Optional<RouteDecision> fast = tryFastRoute(trimmed, ctx);
        if (fast.isPresent()) {
            log.info("Agent 规则路由 userId={} ctx={} → route={}",
                    userId, ctx, fast.get().route());
            return sanitizeClearFlags(fast.get());
        }

        return sanitizeClearFlags(routeByLlm(userId, trimmed, ctx));
    }

    /**
     * 硬格式续聊（各 Contributor 的 tryContinueFastRoute，仅允许 OTP/手机号等）。
     *
     * @param userMessage 用户消息
     * @param ctx         路由上下文
     * @return 命中时返回 continue_*
     */
    private Optional<RouteDecision> tryHardFormatContinue(String userMessage, RouteContext ctx) {
        for (SkillRouteContributor contributor : contributors) {
            Optional<RouteDecision> decision = contributor.tryContinueFastRoute(userMessage, ctx);
            if (decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }

    private RouteDecision routeByLlm(String userId, String userMessage, RouteContext ctx) {
        String prompt = buildPrompt(userMessage, ctx);
        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp == null ? null : resp.content());
        log.info("Agent LLM 路由 userId={} ctx={} → {}", userId, ctx, json);

        try {
            return parseDecision(json);
        } catch (Exception e) {
            log.warn("Agent 路由解析失败，降级 Chat: {}", e.getMessage());
            return RouteDecision.chat();
        }
    }

    /**
     * continue_* 路由不得 clear 自身会话。
     *
     * @param decision 原始决策
     * @return 校正后的决策
     */
    public static RouteDecision sanitizeClearFlags(RouteDecision decision) {
        if (decision == null) {
            return RouteDecision.chat();
        }
        boolean clearTravel = decision.clearTravelPending();
        boolean clearDidi = decision.clearDidiSession();
        boolean clearMcd = decision.clearMcdSession();
        switch (decision.route()) {
            case CONTINUE_TRAVEL -> clearTravel = false;
            case CONTINUE_DIDI -> clearDidi = false;
            case CONTINUE_MCDONALDS -> clearMcd = false;
            default -> {
            }
        }
        if (clearTravel == decision.clearTravelPending()
                && clearDidi == decision.clearDidiSession()
                && clearMcd == decision.clearMcdSession()) {
            return decision;
        }
        return new RouteDecision(
                decision.route(),
                clearTravel,
                clearDidi,
                clearMcd,
                decision.didiIntent(),
                decision.mcdIntent(),
                decision.origin(),
                decision.destination(),
                decision.city(),
                decision.orderId());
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

        StringBuilder stepSection = new StringBuilder("【进行中步骤 Step Cards】\n");
        boolean anyStep = false;
        for (SkillRouteContributor contributor : contributors) {
            for (SkillStepCard card : contributor.stepCards(ctx)) {
                stepSection.append(card.toPromptBlock()).append('\n');
                anyStep = true;
            }
        }
        if (!anyStep) {
            stepSection.append("（无）\n");
        }

        StringBuilder rules = new StringBuilder("【路由规则】\n");
        rules.append("- chat：普通问答，或与当前 Skill 无关的新话题；应 clear 无关 pending\n");
        for (SkillRouteContributor contributor : contributors) {
            rules.append(contributor.routingRulesSection()).append('\n');
        }
        boolean active = SkillSessionOwnership.hasActiveSkillSession(ctx);
        if (active) {
            rules.append("""
                    【重要·LLM-First 会话归属】
                    - 先阅读全部 Step Cards：仅当用户话匹配某 skill 的 waiting_for/accept 时 → continue_该skill
                    - 不匹配任何 Step Card → chat 或 switch 到明确新意图的 Skill，并正确 clear
                    - 多 Skill 同时进行时：裸「取消」优先处理点餐取消或追问取消哪个；禁止变成滴滴「请选择车型」
                    - 例：麦当劳 WAITING_ITEMS + 滴滴 WAITING_CAR_TYPE +「取消」
                      → continue_mcdonalds（取消点餐）或 chat+clear_mcd，禁止 continue_didi
                    - 例：仅滴滴等选车 +「快车」→ continue_didi
                    - 例：滴滴等选车 +「先点麦当劳」→ mcdonalds, clear_didi_session=false
                    - 例：滴滴等选车 +「查北京天气」→ chat, clear_didi_session=true
                    - 禁止用规则关键词硬推下一步；你必须根据 Step Cards 判断
                    """);
        } else {
            rules.append("""
                    【重要】无进行中 Skill 时按意图 ENTER；宽泛口语优先 chat，避免误进。
                    """);
        }

        return """
                你是 Agent 消息路由器。根据【用户消息】、【当前上下文】和【Step Cards】决定链路。

                %s
                %s
                %s
                【用户消息】%s

                只返回 JSON：
                {"route":"chat|didi|continue_didi|travel|continue_travel|mcdonalds|continue_mcdonalds|culture|continue_culture",
                "clear_travel_pending":false,"clear_didi_session":false,"clear_mcd_session":false,
                "didi_intent":"estimate|list_orders|cancel|query|select_car|none",
                "mcd_intent":"order|bind_coupons|points_redeem|bind_account|query_order|none",
                "origin":"","destination":"","city":"","order_id":""}"""
                .formatted(ctxSection, stepSection, rules, userMessage);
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
            case "culture" -> AgentRoute.CULTURE;
            case "continue_culture" -> AgentRoute.CONTINUE_CULTURE;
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
