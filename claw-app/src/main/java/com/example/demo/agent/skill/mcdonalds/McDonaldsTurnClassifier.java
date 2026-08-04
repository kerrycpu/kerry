package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsCartState;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.Set;

/**
 * 麦当劳 Skill 内轮次意图识别：结合会话状态 + 用户消息，判断继续流程还是换动作/换话题。
 *
 * <p>规则快路处理手机号、验证码、明确取消/确认/已支付；其余自然语言走 LLM。</p>
 */
@Slf4j
@Component
public class McDonaldsTurnClassifier {

    private static final Set<String> CANCEL_HINTS = Set.of(
            "取消", "算了", "不用了", "不要了", "放弃", "不点了", "不买了");
    private static final Set<String> PAID_HINTS = Set.of(
            "我已支付", "已支付", "付好了", "支付完成", "付完");
    private static final Set<String> CONFIRM_HINTS = Set.of(
            "确认", "确认下单", "好的", "好", "可以", "行", "对", "是的", "ok", "yes");

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * 单轮用户意图（Skill 内部）。
     */
    public enum TurnIntent {
        /** 继续当前状态的处理逻辑（选地址、选餐等） */
        CONTINUE,
        /** 放弃本次麦当劳流程 */
        CANCEL,
        /** 确认当前步骤（下单、领券等） */
        CONFIRM,
        /** 声称已完成支付 */
        PAID,
        /** 修改购物车/订单明细 */
        MODIFY,
        /** 与麦当劳当前步骤无关，交还 Chat/其他 Skill */
        EXIT
    }

    /**
     * 分类结果。
     *
     * @param intent 轮次意图
     */
    public record TurnClassification(TurnIntent intent) {
    }

    /**
     * @param llmClient    LLM 客户端
     * @param objectMapper JSON 解析
     */
    public McDonaldsTurnClassifier(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 识别用户在当前麦当劳会话中的轮次意图。
     *
     * @param userMessage 用户消息
     * @param session     当前会话
     * @return 分类结果；默认 {@link TurnIntent#CONTINUE}
     */
    public TurnClassification classify(String userMessage, McDonaldsSession session) {
        if (userMessage == null || userMessage.isBlank() || session == null) {
            return new TurnClassification(TurnIntent.CONTINUE);
        }
        String msg = userMessage.trim();
        McDonaldsSession.State state = session.state();

        if (matchesCancel(msg)) {
            return new TurnClassification(TurnIntent.CANCEL);
        }
        if (state == McDonaldsSession.State.WAITING_PAYMENT && matchesPaid(msg)) {
            return new TurnClassification(TurnIntent.PAID);
        }
        if (state == McDonaldsSession.State.WAITING_ORDER_CONFIRM && matchesConfirm(msg)) {
            return new TurnClassification(TurnIntent.CONFIRM);
        }
        if (state == McDonaldsSession.State.WAITING_ORDER_CONFIRM && looksLikeModify(msg)) {
            return new TurnClassification(TurnIntent.MODIFY);
        }
        if (isStructuredInput(state, msg)) {
            return new TurnClassification(TurnIntent.CONTINUE);
        }
        if (!needsLlm(state, msg)) {
            return new TurnClassification(TurnIntent.CONTINUE);
        }
        return classifyByLlm(msg, session);
    }

    private TurnClassification classifyByLlm(String userMessage, McDonaldsSession session) {
        String prompt = """
                你是麦当劳点餐 Skill 的轮次意图识别器。根据【当前状态】和【用户消息】判断用户想做什么。

                当前状态：%s
                子流程：%s
                订单号：%s

                意图（intent）取值：
                - continue：继续当前步骤（选地址、选店、点餐、选规格、回答绑定信息等）
                - cancel：放弃/取消本次麦当劳操作（含「取消订单」「不买了」「算了」）
                - confirm：确认下单或确认领券（仅 WAITING_ORDER_CONFIRM 且用户在同意创建订单）
                - paid：用户声称已完成支付（仅 WAITING_PAYMENT）
                - modify：修改购物车或换商品（仅 WAITING_ORDER_CONFIRM）
                - exit：与麦当劳当前步骤完全无关的新话题（新闻、天气、定时任务、打车、旅游等）

                示例：
                - WAITING_PAYMENT + 「取消订单」→ cancel
                - WAITING_PAYMENT + 「我已支付」→ paid
                - WAITING_ITEMS + 「可乐」→ continue
                - WAITING_ITEMS + 「每天8点发新闻」→ exit
                - WAITING_ORDER_CONFIRM + 「确认下单」→ confirm
                - WAITING_ORDER_CONFIRM + 「换成巨无霸」→ modify

                用户消息：%s

                只返回 JSON：{"intent":"continue"}"""
                .formatted(
                        session.state().name(),
                        blankToDash(session.subFlow()),
                        blankToDash(session.orderId()),
                        userMessage.trim());

        try {
            LlmResponse resp = llmClient.call(prompt);
            JsonNode root = objectMapper.readTree(extractJson(resp.content()));
            TurnIntent intent = parseIntent(textOrEmpty(root, "intent"));
            log.info("McDonalds 轮次 LLM 意图 state={} intent={} msg={}",
                    session.state(), intent, userMessage);
            return new TurnClassification(intent);
        } catch (Exception e) {
            log.warn("McDonalds 轮次 LLM 意图解析失败: {}", e.getMessage());
            return new TurnClassification(TurnIntent.CONTINUE);
        }
    }

    private static boolean needsLlm(McDonaldsSession.State state, String msg) {
        return switch (state) {
            case WAITING_PAYMENT, WAITING_ORDER_CONFIRM, WAITING_ITEMS,
                 WAITING_ADDRESS, WAITING_STORE, WAITING_SCENE -> msg.length() > 6
                    || containsExitTopicHint(msg);
            default -> false;
        };
    }

    private static boolean isStructuredInput(McDonaldsSession.State state, String msg) {
        return switch (state) {
            case WAITING_BIND_PHONE -> McDonaldsIntent.isPhone(msg);
            case WAITING_BIND_OTP -> McDonaldsIntent.isOtpCode(msg);
            case WAITING_BIND_TOKEN -> McDonaldsIntent.looksLikeMcpToken(msg);
            case WAITING_SCENE -> msg.contains("外送") || msg.contains("到店") || msg.contains("自取");
            case WAITING_STORE, WAITING_ADDRESS -> msg.matches("^[1-9]\\d*$") && msg.length() <= 2;
            case WAITING_ITEMS -> McDonaldsCartState.isDoneSelecting(msg)
                    || msg.matches("^[1-9]\\d*$") && msg.length() <= 2;
            default -> false;
        };
    }

    private static boolean matchesCancel(String msg) {
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("取消订单") || lower.contains("不要订单")) {
            return true;
        }
        return CANCEL_HINTS.stream().anyMatch(msg::contains);
    }

    private static boolean matchesPaid(String msg) {
        return PAID_HINTS.stream().anyMatch(msg::contains);
    }

    private static boolean matchesConfirm(String msg) {
        String t = msg.trim().toLowerCase(Locale.ROOT);
        return CONFIRM_HINTS.stream().anyMatch(w -> t.equals(w.toLowerCase(Locale.ROOT)) || t.contains(w));
    }

    private static boolean looksLikeModify(String msg) {
        return msg != null && (msg.contains("换") || msg.contains("改") || msg.contains("加"));
    }

    private static boolean containsExitTopicHint(String msg) {
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("新闻") || lower.contains("天气") || lower.contains("滴滴")
                || lower.contains("打车") || lower.contains("定时") || lower.contains("每天")
                || lower.contains("旅游") || lower.contains("火车");
    }

    private static TurnIntent parseIntent(String raw) {
        if (raw == null || raw.isBlank()) {
            return TurnIntent.CONTINUE;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "cancel" -> TurnIntent.CANCEL;
            case "confirm" -> TurnIntent.CONFIRM;
            case "paid" -> TurnIntent.PAID;
            case "modify" -> TurnIntent.MODIFY;
            case "exit" -> TurnIntent.EXIT;
            default -> TurnIntent.CONTINUE;
        };
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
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
