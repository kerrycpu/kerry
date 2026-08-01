package com.example.demo.agent.skill.didi;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 滴滴 Skill LLM 意图路由器：先判断是否与打车相关，再决定进入哪条分支。
 *
 * <p>避免关键词误触发（如「滴滴有没有订单」被当成估价）。</p>
 */
@Slf4j
@Component
public class DidiIntentClassifier {

    /**
     * LLM 路由结果。
     *
     * @param intent      意图；{@link DidiIntent.Type#ESTIMATE} 等，或 {@code null} 表示无关
     * @param origin      出发地（estimate 时）
     * @param destination 目的地（estimate 时）
     * @param city        城市（可选）
     * @param orderId     订单号（query/cancel 时）
     */
    public record Classification(
            DidiIntent.Type intent,
            String origin,
            String destination,
            String city,
            String orderId) {

        /**
         * 与滴滴无关，应交给 ChatHandler / 其他 Skill。
         */
        public static Classification none() {
            return new Classification(null, "", "", "", "");
        }

        /**
         * 是否应由 DidiSkill 处理。
         *
         * @return intent 非 null 时 true
         */
        public boolean isDidiRelated() {
            return intent != null;
        }
    }

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * @param llmClient      LLM 客户端
     * @param objectMapper   JSON 解析
     */
    public DidiIntentClassifier(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 用 LLM 判断用户消息是否属于滴滴 Skill，并分类意图。
     *
     * @param userMessage 用户消息
     * @return 分类结果；无关时 {@link Classification#none()}
     */
    public Classification classify(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return Classification.none();
        }

        String prompt = """
                你是滴滴打车助手的路由器。判断用户消息是否属于「滴滴叫车/估价/查单/取消」业务。

                意图（intent）取值：
                - none：与滴滴打车操作无关（闲聊、天气、新闻、问滴滴公司背景等）
                - list_orders：问有没有订单、多少订单、我的订单、未完成订单等
                - cancel：取消叫车、取消订单、不要叫了（不含单独回复「确认」）
                - query：查询某一订单状态（尽量填 order_id）
                - estimate：新打车估价/叫车，需提取 origin、destination、city
                - select_car：用户仅在选择车型（快车/专车/豪华车/特惠快车/拼车）

                示例：
                - 「现在滴滴有没有叫车订单」→ list_orders
                - 「滴滴从南京南到中山陵多少钱」→ estimate
                - 「取消订单」「取消叫车」→ cancel
                - 「今天天气怎么样」→ none

                用户消息：%s

                只返回 JSON：
                {"intent":"none","origin":"","destination":"","city":"","order_id":""}"""
                .formatted(userMessage.trim());

        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp.content());
        log.info("DidiSkill LLM 路由: {}", json);

        try {
            JsonNode root = objectMapper.readTree(json);
            DidiIntent.Type intent = parseIntent(textOrEmpty(root, "intent"));
            if (intent == null) {
                return Classification.none();
            }
            return new Classification(
                    intent,
                    textOrEmpty(root, "origin"),
                    textOrEmpty(root, "destination"),
                    textOrEmpty(root, "city"),
                    textOrEmpty(root, "order_id"));
        } catch (Exception e) {
            log.warn("DidiSkill LLM 路由解析失败: {}", e.getMessage());
            return Classification.none();
        }
    }

    private static DidiIntent.Type parseIntent(String raw) {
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
