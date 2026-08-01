package com.example.demo.agent.skill.didi;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.DidiOrderRecord;
import com.example.demo.agent.memory.PendingDidiLocation;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.agent.ReplySender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 滴滴 Skill 独立执行器：估价 → 选车型 → 下单，以及查单/取消。
 *
 * <p>由 {@link com.example.demo.agent.routing.AgentMessageRouter} 统一 LLM 路由后进入；
 * 进行中会话（选车型/取消确认）仍走状态机。</p>
 */
@Slf4j
@Component
public class DidiSkillExecutor {

    private static final String DIDI_TOOL = "didi_ticket";

    private static final Set<String> CONFIRM_WORDS = Set.of(
            "确认", "对", "是的", "好", "可以", "行", "没错", "嗯", "对的",
            "yes", "ok", "okay", "y", "1", "确认。", "好的", "对。", "是的。", "可以。");

    private static final Set<String> CANCEL_WORDS = Set.of(
            "取消", "不", "不对", "错了", "算了", "不用了", "no", "n", "0", "取消。");

    private final DidiRideSessionStore sessionStore;
    private final ToolRegistry toolRegistry;
    private final ContextMemory contextMemory;
    private final DidiIntentClassifier intentClassifier;
    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * @param sessionStore      滴滴会话存取
     * @param toolRegistry      工具注册表
     * @param contextMemory     会话暂存（订单/估价）
     * @param intentClassifier  LLM 意图路由
     * @param llmClient         LLM 客户端（槽位补全）
     * @param objectMapper      JSON 解析
     * @param clock             系统时钟
     */
    public DidiSkillExecutor(DidiRideSessionStore sessionStore, ToolRegistry toolRegistry,
                             ContextMemory contextMemory, DidiIntentClassifier intentClassifier,
                             LlmClient llmClient, ObjectMapper objectMapper, Clock clock) {
        this.sessionStore = sessionStore;
        this.toolRegistry = toolRegistry;
        this.contextMemory = contextMemory;
        this.intentClassifier = intentClassifier;
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 仅处理进行中的滴滴多轮（选车型 / 取消确认 / 补全起终点）。
     *
     * @return true 表示已处理
     */
    public boolean handleActiveSession(String userId, String userMessage, ReplySender sender) throws IOException {
        sessionStore.removeExpired();
        DidiRideSession session = sessionStore.get(userId)
                .orElse(DidiRideSession.idle(clock.millis()));
        return dispatchActiveSession(userId, userMessage, sender, session);
    }

    /**
     * 按统一路由器决策执行滴滴 Skill。
     *
     * @param decision 路由决策（含 didi 子意图与槽位）
     * @return true 表示已处理
     */
    public boolean handleRouted(String userId, String userMessage, ReplySender sender,
                                RouteDecision decision) throws IOException {
        sessionStore.removeExpired();
        DidiRideSession session = sessionStore.get(userId)
                .orElse(DidiRideSession.idle(clock.millis()));

        if (dispatchActiveSession(userId, userMessage, sender, session)) {
            return true;
        }
        if (decision.didiIntent() == null) {
            return false;
        }
        return dispatchIntent(userId, userMessage, sender, session, toClassification(decision));
    }

    /**
     * 规则路由兜底：不调用 LLM，仅依据 {@link DidiIntent} 与会话状态处理。
     *
     * @param userId      用户 ID
     * @param userMessage 用户消息
     * @param sender      iLink 客户端
     * @return true 表示已处理
     */
    public boolean tryHandleRuleBased(String userId, String userMessage, ReplySender sender) throws IOException {
        sessionStore.removeExpired();
        DidiRideSession session = sessionStore.get(userId)
                .orElse(DidiRideSession.idle(clock.millis()));

        if (dispatchActiveSession(userId, userMessage, sender, session)) {
            return true;
        }

        Optional<DidiIntent.Type> intent = DidiIntent.detect(userMessage, session.state());
        if (intent.isEmpty()) {
            return false;
        }
        DidiIntentClassifier.Classification classification = new DidiIntentClassifier.Classification(
                intent.get(),
                session.origin(),
                session.destination(),
                session.city(),
                session.orderId());
        return dispatchIntent(userId, userMessage, sender, session, classification);
    }

    /**
     * 尝试接管滴滴相关消息（兼容测试；生产路径请用 {@link #handleRouted}）。
     *
     * @return true 表示已处理
     */
    public boolean tryHandle(String userId, String userMessage, ReplySender sender) throws IOException {
        sessionStore.removeExpired();
        DidiRideSession session = sessionStore.get(userId)
                .orElse(DidiRideSession.idle(clock.millis()));

        if (dispatchActiveSession(userId, userMessage, sender, session)) {
            return true;
        }

        DidiIntentClassifier.Classification classification = intentClassifier.classify(userMessage);
        if (!classification.isDidiRelated()) {
            log.info("DidiSkill LLM 判定无关，交回正常流程 userId={}", userId);
            return false;
        }
        return dispatchIntent(userId, userMessage, sender, session, classification);
    }

    private boolean dispatchActiveSession(String userId, String userMessage, ReplySender sender,
                                          DidiRideSession session) throws IOException {
        if (session.state() == DidiRideSession.State.WAITING_CANCEL_CONFIRM) {
            return handleCancelConfirm(userId, userMessage, sender, session);
        }
        if (session.state() == DidiRideSession.State.WAITING_LOCATION_CONFIRM) {
            return handleLocationConfirm(userId, userMessage, sender, session);
        }
        if (session.state() == DidiRideSession.State.WAITING_CAR_TYPE) {
            if (DidiIntent.isCancelMessage(userMessage)) {
                return handleAbortPending(userId, sender, session);
            }
            return handleSelectCar(userId, userMessage, sender, session);
        }
        if (isCollectingRoute(session)) {
            return handleEstimate(userId, userMessage, sender, session, null);
        }
        return false;
    }

    private boolean dispatchIntent(String userId, String userMessage, ReplySender sender,
                                   DidiRideSession session,
                                   DidiIntentClassifier.Classification classification) throws IOException {
        return switch (classification.intent()) {
            case ESTIMATE -> handleEstimate(userId, userMessage, sender, session, classification);
            case SELECT_CAR -> handleSelectCar(userId, userMessage, sender, session);
            case LIST_ORDERS -> handleListOrders(userId, sender, session);
            case QUERY -> handleQuery(userId, userMessage, sender, session, classification);
            case CANCEL -> handleCancelRequest(userId, userMessage, sender, session, classification);
        };
    }

    private static DidiIntentClassifier.Classification toClassification(RouteDecision decision) {
        return new DidiIntentClassifier.Classification(
                decision.didiIntent(),
                decision.origin(),
                decision.destination(),
                decision.city(),
                decision.orderId());
    }

    private static boolean isCollectingRoute(DidiRideSession session) {
        if (session.state() != DidiRideSession.State.IDLE) {
            return false;
        }
        boolean hasOrigin = session.origin() != null && !session.origin().isBlank();
        boolean hasDest = session.destination() != null && !session.destination().isBlank();
        return hasOrigin ^ hasDest;
    }

    private boolean handleEstimate(String userId, String userMessage, ReplySender sender,
                                   DidiRideSession session,
                                   DidiIntentClassifier.Classification classification) throws IOException {
        Map<String, String> slots = classification != null
                ? slotsFromClassification(classification)
                : extractRideSlots(userMessage);
        String origin = firstNonBlank(slots.get("origin"), session.origin());
        String destination = firstNonBlank(slots.get("destination"), session.destination());
        String city = firstNonBlank(slots.get("city"), session.city());

        if (origin.isBlank() || destination.isBlank()) {
            long now = clock.millis();
            DidiRideSession updated = new DidiRideSession(
                    DidiRideSession.State.IDLE, origin, destination, city,
                    "", "", "", now);
            sessionStore.save(userId, updated);
            String ask = origin.isBlank() && destination.isBlank()
                    ? "请告诉我出发地和目的地（如：南京南 → 中山陵）"
                    : origin.isBlank()
                    ? "请告诉我出发地"
                    : "请告诉我目的地";
            sender.sendText(userId, ask);
            log.info("DidiSkill 缺起终点，反问 userId={}", userId);
            return true;
        }

        Map<String, String> input = new LinkedHashMap<>();
        input.put("action", "resolve_poi");
        input.put("origin", origin);
        input.put("destination", destination);
        if (!city.isBlank()) {
            input.put("city", city);
        }

        String result = toolRegistry.execute(DIDI_TOOL, userId, toJson(input));
        long now = clock.millis();

        if (result.startsWith("错误：")) {
            sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, now));
            sender.sendText(userId, result);
            return true;
        }

        DidiRideSession waiting = new DidiRideSession(
                DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                origin, destination, city, "", "", "", now);
        sessionStore.save(userId, waiting);
        sender.sendText(userId, result);
        log.info("DidiSkill POI 解析完成，等待用户确认 userId={}", userId);
        return true;
    }

    /**
     * 用户确认或纠正上下车点后进入估价。
     */
    private boolean handleLocationConfirm(String userId, String userMessage, ReplySender sender,
                                          DidiRideSession session) throws IOException {
        if (DidiIntent.isCancelMessage(userMessage)) {
            return handleAbortLocation(userId, sender, session);
        }
        if (isConfirm(userMessage.trim())) {
            return runEstimateAfterLocationConfirm(userId, sender, session);
        }
        if (DidiIntent.isLocationCorrection(userMessage)) {
            return handleLocationCorrection(userId, userMessage, sender, session);
        }
        sender.sendText(userId, """
                请确认上下车点是否正确。
                · 回复「确认」开始估价
                · 不对请说明，如「下车改成断桥」
                · 回复「取消叫车」放弃本次""");
        return true;
    }

    private boolean runEstimateAfterLocationConfirm(String userId, ReplySender sender,
                                                    DidiRideSession session) throws IOException {
        Optional<PendingDidiLocation> pending = contextMemory.getPendingDidiLocation(userId);
        if (pending.isEmpty() || !pending.get().hasCoordinates()) {
            sender.sendText(userId, "未找到待确认的上下车点，请重新说出发地和目的地。");
            sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
            return true;
        }
        PendingDidiLocation loc = pending.get();
        Map<String, String> input = new LinkedHashMap<>();
        input.put("action", "estimate");
        input.put("origin", loc.resolvedOrigin());
        input.put("destination", loc.resolvedDestination());
        input.put("origin_lat", loc.originLat());
        input.put("origin_lng", loc.originLng());
        input.put("dest_lat", loc.destLat());
        input.put("dest_lng", loc.destLng());
        if (!loc.city().isBlank()) {
            input.put("city", loc.city());
        }

        String result = toolRegistry.execute(DIDI_TOOL, userId, toJson(input));
        long now = clock.millis();
        contextMemory.clearPendingDidiLocation(userId);

        if (result.startsWith("错误：")) {
            sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, now));
            sender.sendText(userId, result);
            return true;
        }

        DidiRideSession waiting = new DidiRideSession(
                DidiRideSession.State.WAITING_CAR_TYPE,
                loc.userOrigin(), loc.userDestination(), loc.city(),
                "", "", "", now);
        sessionStore.save(userId, waiting);
        sender.sendText(userId, result + "\n\n请选择车型：快车 / 特惠快车 / 专车 / 拼车 / 豪华车");
        log.info("DidiSkill 估价完成，等待选车型 userId={}", userId);
        return true;
    }

    private boolean handleLocationCorrection(String userId, String userMessage, ReplySender sender,
                                             DidiRideSession session) throws IOException {
        Map<String, String> slots = extractRideSlots(userMessage);
        String origin = firstNonBlank(slots.get("origin"), session.origin());
        String destination = firstNonBlank(slots.get("destination"), session.destination());
        String city = firstNonBlank(slots.get("city"), session.city());
        if (origin.isBlank() || destination.isBlank()) {
            sender.sendText(userId, "请说明要改的上车点或下车点，例如「下车改成断桥」。");
            return true;
        }
        return handleEstimate(userId, userMessage, sender,
                session.withRoute(origin, destination, city, clock.millis()), null);
    }

    private boolean handleAbortLocation(String userId, ReplySender sender,
                                        DidiRideSession session) throws IOException {
        contextMemory.clearPendingDidiLocation(userId);
        contextMemory.clearPendingDidiRide(userId);
        sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
        sender.sendText(userId, "已取消本次打车。如需重新估价，请再说出发地和目的地。");
        log.info("DidiSkill 用户取消待确认上下车点 userId={}", userId);
        return true;
    }

    private boolean handleSelectCar(String userId, String userMessage, ReplySender sender,
                                      DidiRideSession session) throws IOException {
        Optional<String> carType = DidiIntent.parseCarType(userMessage);
        if (carType.isEmpty()) {
            sender.sendText(userId, "请选择车型：快车 / 特惠快车 / 专车 / 拼车 / 豪华车");
            return true;
        }

        Map<String, String> input = Map.of(
                "action", "create",
                "car_type", carType.get());
        String result = toolRegistry.execute(DIDI_TOOL, userId, toJson(input));
        if (result.startsWith("错误：")) {
            sessionStore.save(userId, session.withState(DidiRideSession.State.WAITING_CAR_TYPE, clock.millis()));
            sender.sendText(userId, result + "\n\n下单未成功，请检查滴滴账号支付设置后重选车型，或说「取消叫车」放弃本次估价。");
            log.warn("DidiSkill 下单失败 userId={} carType={} reason={}", userId, carType.get(), result);
            return true;
        }
        long now = clock.millis();
        String orderId = DidiIntent.parseOrderId(result).orElse("");
        DidiRideSession done = new DidiRideSession(
                DidiRideSession.State.DONE,
                session.origin(), session.destination(), session.city(),
                carType.get(), orderId, "", now);
        sessionStore.save(userId, done);
        sender.sendText(userId, result);
        log.info("DidiSkill 下单完成 userId={} carType={} orderId={}", userId, carType.get(), orderId);
        return true;
    }

    /**
     * 估价后未下单前用户取消，清除暂存估价。
     */
    private boolean handleAbortPending(String userId, ReplySender sender,
                                       DidiRideSession session) throws IOException {
        contextMemory.clearPendingDidiRide(userId);
        contextMemory.clearPendingDidiLocation(userId);
        sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
        sender.sendText(userId, "已取消本次打车。如需重新估价，请再说出发地和目的地。");
        log.info("DidiSkill 用户取消待下单估价 userId={}", userId);
        return true;
    }

    private boolean handleListOrders(String userId, ReplySender sender,
                                     DidiRideSession session) throws IOException {
        String result = toolRegistry.execute(DIDI_TOOL, userId,
                toJson(Map.of("action", "list_orders")));
        sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
        sender.sendText(userId, result);
        return true;
    }

    private boolean handleQuery(String userId, String userMessage, ReplySender sender,
                                DidiRideSession session,
                                DidiIntentClassifier.Classification classification) throws IOException {
        String orderId = firstNonBlank(classification != null ? classification.orderId() : "",
                DidiIntent.parseOrderId(userMessage).orElse(
                        session.orderId() != null ? session.orderId() : ""));
        if (orderId.isBlank()) {
            sender.sendText(userId, "请提供订单号，或先说「我的订单」查看列表");
            return true;
        }

        String result = toolRegistry.execute(DIDI_TOOL, userId,
                toJson(Map.of("action", "query", "order_id", orderId)));
        sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
        sender.sendText(userId, result);
        return true;
    }

    private boolean handleCancelRequest(String userId, String userMessage, ReplySender sender,
                                        DidiRideSession session,
                                        DidiIntentClassifier.Classification classification) throws IOException {
        String orderId = resolveCancelOrderId(userId, userMessage, session, classification);
        if (orderId.isBlank()) {
            sender.sendText(userId, "未找到可取消的订单。可说「我的订单」查看，或提供订单号。");
            return true;
        }

        long now = clock.millis();
        DidiRideSession waiting = new DidiRideSession(
                DidiRideSession.State.WAITING_CANCEL_CONFIRM,
                session.origin(), session.destination(), session.city(),
                session.carType(), session.orderId(), orderId, now);
        sessionStore.save(userId, waiting);
        sender.sendText(userId, "确认取消订单 " + orderId + " 吗？回复「确认」执行取消，回复「取消」放弃。");
        return true;
    }

    private boolean handleCancelConfirm(String userId, String userMessage, ReplySender sender,
                                        DidiRideSession session) throws IOException {
        String trimmed = userMessage.trim();
        if (isConfirm(trimmed)) {
            String orderId = session.pendingCancelOrderId();
            String result = toolRegistry.execute(DIDI_TOOL, userId,
                    toJson(Map.of("action", "cancel", "order_id", orderId)));
            sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
            sender.sendText(userId, result);
            return true;
        }
        if (isCancel(trimmed)) {
            sessionStore.save(userId, session.withState(DidiRideSession.State.DONE, clock.millis()));
            sender.sendText(userId, "已放弃取消操作。");
            return true;
        }
        sender.sendText(userId, "请回复「确认」取消订单，或「取消」放弃。");
        return true;
    }

    /**
     * 解析待取消订单号：消息内显式订单号 → session → 本 session 最近未取消订单。
     */
    private String resolveCancelOrderId(String userId, String userMessage, DidiRideSession session,
                                        DidiIntentClassifier.Classification classification) {
        if (classification != null && classification.orderId() != null && !classification.orderId().isBlank()) {
            return classification.orderId();
        }
        Optional<String> parsed = DidiIntent.parseOrderId(userMessage);
        if (parsed.isPresent()) {
            return parsed.get();
        }
        if (session.orderId() != null && !session.orderId().isBlank()) {
            return session.orderId();
        }
        List<DidiOrderRecord> orders = contextMemory.listDidiOrders(userId);
        for (int i = orders.size() - 1; i >= 0; i--) {
            DidiOrderRecord record = orders.get(i);
            if (!"已取消".equals(record.status())) {
                return record.orderId();
            }
        }
        return "";
    }

    private static Map<String, String> slotsFromClassification(DidiIntentClassifier.Classification c) {
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("origin", c.origin());
        slots.put("destination", c.destination());
        slots.put("city", c.city());
        return slots;
    }

    private Map<String, String> extractRideSlots(String userMessage) {
        String prompt = """
                从用户消息中提取滴滴打车所需信息。识别口语如「从A到B」「A去B」。
                严格返回 JSON：{"origin":"","destination":"","city":""}
                用户消息：%s
                只返回 JSON，不要其他内容。""".formatted(userMessage);

        LlmResponse resp = llmClient.call(prompt);
        String json = extractJson(resp.content());
        log.info("DidiSkill 槽位提取: {}", json);

        Map<String, String> result = new LinkedHashMap<>();
        result.put("origin", "");
        result.put("destination", "");
        result.put("city", "");
        try {
            JsonNode root = objectMapper.readTree(json);
            result.put("origin", textOrEmpty(root, "origin"));
            result.put("destination", textOrEmpty(root, "destination"));
            result.put("city", textOrEmpty(root, "city"));
        } catch (Exception e) {
            log.warn("DidiSkill 槽位解析失败: {}", e.getMessage());
        }
        return result;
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

    private String toJson(Map<String, String> fields) {
        try {
            return objectMapper.writeValueAsString(fields);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        return fallback != null ? fallback.trim() : "";
    }

    private static boolean isConfirm(String text) {
        return CONFIRM_WORDS.contains(text.toLowerCase());
    }

    private static boolean isCancel(String text) {
        return CANCEL_WORDS.contains(text.toLowerCase());
    }
}
