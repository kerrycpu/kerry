package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.DidiOrderRecord;
import com.example.demo.agent.memory.workflow.PendingDidiLocation;
import com.example.demo.agent.memory.workflow.PendingDidiRide;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.didi.DidiLandmarks;
import com.example.demo.service.didi.DidiPoiCandidate;
import com.example.demo.service.didi.DidiResolveOutcome;
import com.example.demo.service.didi.DidiRideOutcome;
import com.example.demo.service.didi.DidiRideService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 滴滴打车 Tool —— 查询估价、下单、查单、取消订单。
 *
 * <p>估价成功后会暂存 traceId 与车型 productCategory；用户仅回复车型时自动复用。</p>
 */
@Slf4j
@Component
public class DidiTool implements Tool {

    private static final Pattern ORDER_ID_PATTERN = Pattern.compile("订单号[：:]\\s*(\\S+)");
    /** 查单间隔，避免滴滴 MCP 并发限流 */
    private static final long QUERY_INTERVAL_MS = 200;

    private final DidiRideService didiRideService;
    private final ContextMemory contextMemory;

    /**
     * @param didiRideService 滴滴打车服务
     * @param contextMemory   会话暂存（估价 traceId / 车型映射）
     */
    public DidiTool(DidiRideService didiRideService, ContextMemory contextMemory) {
        this.didiRideService = didiRideService;
        this.contextMemory = contextMemory;
    }

    @Override
    public String name() {
        return "didi_ticket";
    }

    /**
     * 滴滴由 {@link com.example.demo.agent.skill.didi.DidiSkillExecutor} 接管，不向 Chat LLM 暴露。
     *
     * @param userMessage 用户消息（未使用）
     * @return 恒为 false
     */
    @Override
    public boolean supports(String userMessage) {
        return false;
    }

    @Override
    public String description() {
        return "滴滴打车：查询不同车型估价、创建打车订单、查询订单状态、取消订单。"
                + "用户要滴滴时只调本工具，不要先调 amap。"
                + "action=resolve_poi 解析上下车点（origin + destination，展示 POI 供用户确认后再 estimate）；"
                + "action=estimate 估价（origin + destination；已确认 POI 时传 origin_lat/lng 与 dest_lat/lng）；"
                + "create 下单（只需 car_type，系统自动复用上一轮 estimate 的 traceId 与 productCategory）；"
                + "list_orders 列出本 session 全部订单并查最新状态（用户问有多少订单/未完成订单时用，勿从历史/RAG 猜订单号）；"
                + "query 查单个订单（需 order_id，须来自 create 或 list_orders）；"
                + "cancel 取消订单（需 order_id，需用户确认）。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("action", Map.of(
                "type", "string",
                "enum", List.of("resolve_poi", "estimate", "create", "list_orders", "query", "cancel"),
                "description", "resolve_poi 解析 POI / estimate 估价 / create 下单 / list_orders 列出并查全部订单 / query 查单 / cancel 取消"));
        properties.put("origin", Map.of(
                "type", "string",
                "description", "出发地地址（estimate 时必填）"));
        properties.put("destination", Map.of(
                "type", "string",
                "description", "目的地地址（estimate 时必填）"));
        properties.put("city", Map.of(
                "type", "string",
                "description", "城市（可选，如 南京；用户未说城市但提到新街口/中山陵等地标时建议传入）"));
        properties.put("origin_lat", Map.of(
                "type", "string",
                "description", "出发地纬度（可选，通常无需传入）"));
        properties.put("origin_lng", Map.of(
                "type", "string",
                "description", "出发地经度（可选，通常无需传入）"));
        properties.put("dest_lat", Map.of(
                "type", "string",
                "description", "目的地纬度（可选，通常无需传入）"));
        properties.put("dest_lng", Map.of(
                "type", "string",
                "description", "目的地经度（可选，通常无需传入）"));
        properties.put("car_type", Map.of(
                "type", "string",
                "enum", List.of("快车", "特惠快车", "专车", "拼车", "豪华车"),
                "description", "车型选择（create 时必填，须与 estimate 返回的车型名一致）"));
        properties.put("order_id", Map.of(
                "type", "string",
                "description", "订单号（query/cancel 时必填，须来自下单结果）"));
        properties.put("phone", Map.of(
                "type", "string",
                "description", "联系电话（create 时可选）"));
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", List.of("action"));
    }

    @Override
    public String execute(String userId, String input) {
        return executeInternal(userId, input);
    }

    @Override
    public String execute(String input) {
        return executeInternal(null, input);
    }

    private String executeInternal(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数（estimate/create/query/cancel）";
        }

        log.info("DidiTool 执行: action={}", action);

        try {
            return switch (action) {
                case "resolve_poi" -> resolvePoi(userId, input);
                case "estimate" -> estimate(userId, input);
                case "create" -> create(userId, input);
                case "list_orders" -> listOrders(userId);
                case "query" -> query(input);
                case "cancel" -> cancel(userId, input);
                default -> "错误：不支持的操作 " + action
                        + "，可选 resolve_poi / estimate / create / list_orders / query / cancel";
            };
        } catch (Exception e) {
            log.error("DidiTool 执行异常 action={}: {}", action, e.getMessage());
            return "错误：滴滴打车服务异常 — " + e.getMessage();
        }
    }

    private String resolvePoi(String userId, String input) {
        String rawOrigin = ToolJson.field(input, "origin", "");
        String rawDestination = ToolJson.field(input, "destination", "");
        String city = ToolJson.field(input, "city", "");
        if (rawOrigin.isBlank() || rawDestination.isBlank()) {
            return "错误：resolve_poi 需要 origin 和 destination";
        }
        DidiResolveOutcome outcome = didiRideService.resolvePoi(rawOrigin, rawDestination, city);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        DidiPoiCandidate origin = outcome.origin();
        DidiPoiCandidate destination = outcome.destination();
        if (userId != null && origin != null && destination != null) {
            contextMemory.savePendingDidiLocation(userId, new PendingDidiLocation(
                    rawOrigin.trim(),
                    rawDestination.trim(),
                    city.trim(),
                    origin.displayName(),
                    destination.displayName(),
                    origin.latText(),
                    origin.lngText(),
                    destination.latText(),
                    destination.lngText()));
            log.info("已缓存待确认上下车点 userId={} origin={} dest={}",
                    userId, origin.displayName(), destination.displayName());
        }
        return "【滴滴上下车点确认】\n\n" + outcome.text();
    }

    private String estimate(String userId, String input) {
        String rawOrigin = ToolJson.field(input, "origin", "");
        String rawDestination = ToolJson.field(input, "destination", "");
        String city = ToolJson.field(input, "city", "");
        if (city.isBlank()) {
            Optional<String> originCity = DidiLandmarks.inferCity(rawOrigin);
            Optional<String> destCity = DidiLandmarks.inferCity(rawDestination);
            if (originCity.isPresent() && originCity.equals(destCity)) {
                city = originCity.get();
            } else if (originCity.isPresent()) {
                city = originCity.get();
            } else if (destCity.isPresent()) {
                city = destCity.get();
            }
        }
        String origin = DidiLandmarks.enrichAddress(rawOrigin, city);
        String destination = DidiLandmarks.enrichAddress(rawDestination, city);
        if (origin.isBlank() || destination.isBlank()) {
            return "错误：估价需要提供 origin（出发地）和 destination（目的地）";
        }
        if (!origin.equals(rawOrigin) || !destination.equals(rawDestination)) {
            log.info("地址已补全城市: {} → {}, {} → {}", rawOrigin, origin, rawDestination, destination);
        }

        String originLat = ToolJson.field(input, "origin_lat", "");
        String originLng = ToolJson.field(input, "origin_lng", "");
        String destLat = ToolJson.field(input, "dest_lat", "");
        String destLng = ToolJson.field(input, "dest_lng", "");

        if (userId != null && (originLat.isBlank() || destLat.isBlank())) {
            Optional<PendingDidiLocation> pendingLoc = contextMemory.getPendingDidiLocation(userId);
            if (pendingLoc.isPresent() && pendingLoc.get().hasCoordinates()) {
                PendingDidiLocation loc = pendingLoc.get();
                origin = loc.resolvedOrigin();
                destination = loc.resolvedDestination();
                originLat = loc.originLat();
                originLng = loc.originLng();
                destLat = loc.destLat();
                destLng = loc.destLng();
            }
        }

        DidiRideOutcome outcome = didiRideService.estimatePrice(
                origin, destination, originLat, originLng, destLat, destLng);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        if (userId != null) {
            Map<String, String> prices = PendingDidiRide.parsePricesFromEstimateText(outcome.text());
            contextMemory.savePendingDidiRide(userId, new PendingDidiRide(
                    origin, destination, originLat, originLng, destLat, destLng,
                    outcome.estimateTraceId(), outcome.productCategoriesByName(), prices));
            log.info("已缓存滴滴估价上下文 userId={} traceId={} products={}",
                    userId, outcome.estimateTraceId(), outcome.productCategoriesByName().keySet());
        }
        return "【滴滴打车估价】\n\n" + outcome.text();
    }

    private String create(String userId, String input) {
        String carType = ToolJson.field(input, "car_type", "");
        if (carType.isBlank()) {
            return "错误：下单需要选择 car_type（快车/特惠快车/专车/拼车/豪华车），请先调用 estimate 估价后由用户确认";
        }

        Optional<PendingDidiRide> pending = userId != null
                ? contextMemory.getPendingDidiRide(userId)
                : Optional.empty();
        if (pending.isEmpty() || !pending.get().hasTraceId()) {
            return "错误：未找到有效估价记录，请先调用 estimate 获取价格并等待用户确认车型";
        }

        PendingDidiRide ride = pending.get();
        Optional<String> productCategory = ride.resolveProductCategory(carType);
        if (productCategory.isEmpty()) {
            return "错误：估价结果中未找到车型「" + carType + "」，可选："
                    + String.join("、", ride.productCategoriesByName().keySet());
        }

        String phone = ToolJson.field(input, "phone", "");
        log.info("create 复用 traceId userId={} carType={} productCategory={}",
                userId, carType, productCategory.get());

        DidiRideOutcome outcome = didiRideService.createOrder(
                ride.estimateTraceId(), productCategory.get(), phone);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        String displayText = formatCreateSuccess(ride, carType, outcome.text());
        if (userId != null) {
            extractOrderId(displayText).ifPresent(orderId -> contextMemory.saveDidiOrder(
                    userId, new DidiOrderRecord(
                            orderId, ride.origin(), ride.destination(), carType, "已下单")));
        }
        return "【滴滴打车下单】\n\n" + displayText;
    }

    private String listOrders(String userId) {
        if (userId == null) {
            return "错误：list_orders 需要用户上下文";
        }
        List<DidiOrderRecord> records = contextMemory.listDidiOrders(userId);
        if (records.isEmpty()) {
            return "本 session 暂无滴滴订单。请先 estimate 估价并 create 下单；"
                    + "勿使用对话历史或知识库中的旧订单号。";
        }

        StringBuilder sb = new StringBuilder("【本 session 滴滴订单】共 ").append(records.size()).append(" 单\n\n");
        int completed = 0;
        int pending = 0;
        for (int i = 0; i < records.size(); i++) {
            DidiOrderRecord record = records.get(i);
            if (i > 0) {
                sleepQuietly(QUERY_INTERVAL_MS);
            }
            DidiRideOutcome outcome = didiRideService.queryOrder(record.orderId());
            sb.append("---\n");
            sb.append(record.origin()).append(" → ").append(record.destination());
            sb.append("（").append(record.carType()).append("）\n");
            sb.append("订单号：").append(record.orderId()).append("\n");
            if (outcome.ok()) {
                sb.append(outcome.text()).append("\n");
                if (isCompletedStatus(outcome.text())) {
                    completed++;
                } else if (isCancelledStatus(outcome.text())) {
                    completed++;
                } else {
                    pending++;
                }
            } else {
                sb.append("查询失败：").append(outcome.errorMessage()).append("\n");
                pending++;
            }
        }
        sb.append("\n汇总：已完成/已取消 ").append(completed)
                .append(" 单，进行中/未完成 ").append(pending).append(" 单");
        return sb.toString();
    }

    private String query(String input) {
        String orderId = ToolJson.field(input, "order_id", "");
        if (orderId.isBlank()) {
            return "错误：查单需要提供 order_id（订单号，来自下单结果）";
        }

        DidiRideOutcome outcome = didiRideService.queryOrder(orderId);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return "【订单状态】\n\n" + outcome.text();
    }

    private String cancel(String userId, String input) {
        String orderId = ToolJson.field(input, "order_id", "");
        if (orderId.isBlank()) {
            return "错误：取消订单需要提供 order_id（订单号，来自下单结果）";
        }

        DidiRideOutcome outcome = didiRideService.cancelOrder(orderId);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        if (userId != null) {
            contextMemory.updateDidiOrderStatus(userId, orderId, "已取消");
        }
        return "【取消订单】\n\n" + outcome.text();
    }

    private static Optional<String> extractOrderId(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = ORDER_ID_PATTERN.matcher(text);
        return matcher.find() ? Optional.of(matcher.group(1).trim()) : Optional.empty();
    }

    /**
     * 用本地估价路线重建下单成功文案；沙箱 MCP 常返回固定测试路线（如北京西站→西二旗）。
     */
    private static String formatCreateSuccess(PendingDidiRide ride, String carType, String mcpText) {
        String orderId = extractOrderId(mcpText).orElse("—");
        String status = extractStatus(mcpText).orElse("已下单");
        return """
                ✅ 订单已创建

                订单号：%s
                出发地：%s
                目的地：%s
                车型：%s
                状态：%s

                司机接单后将在滴滴 App 内通知，请保持手机畅通。"""
                .formatted(orderId, ride.origin(), ride.destination(), carType, status);
    }

    private static Optional<String> extractStatus(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("状态")) {
                continue;
            }
            int colon = Math.max(trimmed.indexOf('：'), trimmed.indexOf(':'));
            if (colon < 0) {
                continue;
            }
            String status = trimmed.substring(colon + 1).trim();
            if ("created".equalsIgnoreCase(status)) {
                return Optional.of("已下单");
            }
            if (!status.isBlank()) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    private static boolean isCompletedStatus(String text) {
        return text != null && (text.contains("已完成") || text.contains("行程结束") || text.contains("已到达"));
    }

    private static boolean isCancelledStatus(String text) {
        return text != null && text.contains("已取消");
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
