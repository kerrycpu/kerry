package com.example.demo.service.didi.impl;

import com.example.demo.service.didi.DidiEstimateResult;
import com.example.demo.service.didi.DidiLandmarks;
import com.example.demo.service.didi.DidiPoiCandidate;
import com.example.demo.service.amap.AmapOutcome;
import com.example.demo.service.amap.AmapService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;

/**
 * 滴滴出行 MCP Server HTTP 客户端（JSON-RPC 2.0）。
 *
 * <p>对接滴滴官方 MCP：
 * <a href="https://mcp.didichuxing.com/">滴滴 MCP 控制台</a>
 * </p>
 *
 * <h3>使用的 MCP Tools</h3>
 * <ul>
 *   <li>{@code maps_textsearch} — 地址→经纬度</li>
 *   <li>{@code taxi_estimate} — 多车型估价（免费）</li>
 *   <li>{@code taxi_create_order} — 创建订单（Pro）</li>
 *   <li>{@code taxi_query_order} — 查订单（Pro）</li>
 *   <li>{@code taxi_cancel_order} — 取消订单（Pro）</li>
 * </ul>
 */
@Slf4j
@Component
public class DidiApiClient {

    private static final Pattern LOCATION_PAIR = Pattern.compile(
            "\"location\"\\s*:\\s*\"([\\d.]+)\\s*,\\s*([\\d.]+)\"");
    private static final Pattern LNG_LAT_PAIR = Pattern.compile(
            "\"lng\"\\s*:\\s*([\\d.]+)[\\s\\S]{0,80}?\"lat\"\\s*:\\s*([\\d.]+)");
    private static final Pattern AMAP_COORD = Pattern.compile("坐标[：:]([\\d.]+)\\s*,\\s*([\\d.]+)");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final AmapService amapService;
    private final String mcpUrl;
    private final boolean enabled;

    public DidiApiClient(
            ObjectMapper objectMapper,
            @Value("${didi.mcp.url:https://mcp.didichuxing.com/mcp-servers-sandbox}") String mcpUrl,
            @Value("${didi.mcp.key:}") String apiKey,
            @Value("${didi.enabled:true}") boolean enabled,
            @Value("${didi.http.connect-timeout:PT5S}") Duration connectTimeout,
            @Value("${didi.http.read-timeout:PT15S}") Duration readTimeout,
            @org.springframework.beans.factory.annotation.Autowired(required = false)
            AmapService amapService) {
        this.objectMapper = objectMapper;
        this.amapService = amapService;
        this.enabled = enabled;
        if (apiKey != null && !apiKey.isBlank()) {
            this.mcpUrl = mcpUrl + "?key=" + apiKey;
        } else {
            this.mcpUrl = mcpUrl;
        }
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
        log.info("滴滴 MCP 客户端初始化: url={} keyConfigured={}",
                mcpUrl, apiKey != null && !apiKey.isBlank());
        if (apiKey != null && !apiKey.isBlank()) {
            discoverTools();
        }
    }

    // ──────────────────── 公开方法 ────────────────────

    /**
     * 多车型估价。先通过 maps_textsearch 解析起终点经纬度，再调 taxi_estimate。
     * 如果调用方已提供经纬度则跳过 geocode。
     */
    public DidiEstimateResult estimatePrice(String origin, String destination,
                                            String originLat, String originLng,
                                            String destLat, String destLng) {
        checkEnabled();

        double fromLng, fromLat, toLng, toLat;

        if (!isBlank(originLng) && !isBlank(originLat)) {
            fromLng = Double.parseDouble(originLng);
            fromLat = Double.parseDouble(originLat);
        } else {
            JsonNode originGeo = geocode(origin);
            fromLng = originGeo.path("lng").asDouble();
            fromLat = originGeo.path("lat").asDouble();
        }

        if (!isBlank(destLng) && !isBlank(destLat)) {
            toLng = Double.parseDouble(destLng);
            toLat = Double.parseDouble(destLat);
        } else {
            JsonNode destGeo = geocode(destination);
            toLng = destGeo.path("lng").asDouble();
            toLat = destGeo.path("lat").asDouble();
        }

        ObjectNode args = objectMapper.createObjectNode();
        args.put("from_lng", String.valueOf(fromLng));
        args.put("from_lat", String.valueOf(fromLat));
        args.put("from_name", origin);
        args.put("to_lng", String.valueOf(toLng));
        args.put("to_lat", String.valueOf(toLat));
        args.put("to_name", destination);

        JsonNode result = callTool("taxi_estimate", args);

        StringBuilder sb = new StringBuilder();
        sb.append("出发地：").append(origin).append("\n");
        sb.append("目的地：").append(destination).append("\n");

        Map<String, String> categories = new LinkedHashMap<>();
        String traceId = "";

        JsonNode structured = result.path("structuredContent");
        if (!structured.isMissingNode() && !structured.isNull()) {
            traceId = structured.path("traceId").asText("");
            JsonNode items = structured.path("items");
            if (items.isArray() && !items.isEmpty()) {
                sb.append("\n【车型估价】\n");
                for (JsonNode item : items) {
                    String name = item.path("productName").asText("");
                    String category = item.path("productCategory").asText("");
                    String price = item.path("priceText").asText("");
                    if (!name.isBlank() && !category.isBlank()) {
                        categories.put(name, category);
                    }
                    sb.append("• ").append(name);
                    if (!price.isBlank()) {
                        sb.append("：").append(price);
                    }
                    sb.append("\n");
                }
            }
        }

        if (categories.isEmpty()) {
            appendLegacyEstimateBody(sb, result);
        }

        if (!traceId.isBlank()) {
            sb.append("\n（traceId 已缓存，确认车型后可直接下单）");
        }

        return new DidiEstimateResult(sb.toString(), traceId, categories);
    }

    /**
     * 关键词搜索 POI，返回按匹配分排序的候选（最多 3 条）。
     *
     * @param keyword 搜索词（建议已 enrich）
     * @param city    城市短名，如「杭州」；可空
     * @return 候选列表；无结果时抛 {@link DidiMcpException}
     */
    public List<DidiPoiCandidate> searchPoi(String keyword, String city) {
        checkEnabled();
        if (isBlank(keyword)) {
            throw new DidiMcpException("缺少搜索关键词");
        }
        Optional<double[]> pinned = DidiLandmarks.pinnedCoordinates(keyword);
        if (pinned.isPresent()) {
            double[] coords = pinned.get();
            return List.of(new DidiPoiCandidate(keyword, "", coords[0], coords[1], 100));
        }
        String cityForSearch = isBlank(city) ? extractCityShort(keyword) : city.trim();
        for (String variant : DidiLandmarks.geocodeKeywordVariants(keyword)) {
            try {
                List<DidiPoiCandidate> candidates = searchPoiOnce(variant, cityForSearch);
                if (!candidates.isEmpty()) {
                    return candidates;
                }
            } catch (DidiMcpException e) {
                log.debug("searchPoi 失败 keyword={}: {}", variant, e.getMessage());
            }
        }
        throw new DidiMcpException("未找到地址：" + keyword);
    }

    private List<DidiPoiCandidate> searchPoiOnce(String keyword, String cityShort) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("keywords", keyword);
        args.put("city", toMcpCityName(cityShort));
        JsonNode result = callTool("maps_textsearch", args);
        List<PoiCandidate> raw = collectPoiCandidates(result);
        if (raw.isEmpty()) {
            throw new DidiMcpException("未找到地址：" + keyword);
        }
        return raw.stream()
                .map(c -> new DidiPoiCandidate(
                        c.displayName(),
                        c.address(),
                        c.lng(),
                        c.lat(),
                        scorePoi(c, keyword)))
                .sorted(Comparator.comparingInt(DidiPoiCandidate::score).reversed())
                .limit(3)
                .collect(Collectors.toList());
    }

    private static String toMcpCityName(String cityShort) {
        if (cityShort == null || cityShort.isBlank()) {
            return "杭州市";
        }
        return cityShort.endsWith("市") ? cityShort : cityShort + "市";
    }

    private void appendLegacyEstimateBody(StringBuilder sb, JsonNode result) {
        JsonNode estimateData = result.path("data");
        if (estimateData.isMissingNode()) {
            estimateData = result;
        }
        if (estimateData.has("_text")) {
            sb.append("\n").append(estimateData.path("_text").asText()).append("\n");
            return;
        }
        if (estimateData.has("distance")) {
            sb.append("预估距离：").append(estimateData.path("distance").asText()).append("\n");
        }
        if (estimateData.has("duration")) {
            sb.append("预计用时：").append(estimateData.path("duration").asText()).append("\n");
        }
        JsonNode products = firstArray(estimateData, "products", "product_list", "car_list");
        if (products.isArray() && !products.isEmpty()) {
            sb.append("\n【车型估价】\n");
            for (JsonNode p : products) {
                String name = firstText(p, "name", "product_name", "car_name");
                String priceRange = firstText(p, "estimate_price", "price_range", "price", "estimate_fee");
                String waitTime = firstText(p, "wait_time", "eta");
                sb.append("• ").append(name);
                if (!priceRange.isBlank()) {
                    sb.append("：").append(priceRange);
                }
                if (!waitTime.isBlank()) {
                    sb.append("（约 ").append(waitTime).append(" 到达）");
                }
                sb.append("\n");
            }
        }
    }

    /**
     * 创建订单（Pro 权限）。仅传 estimate_trace_id + product_category（均为字符串）。
     */
    public String createOrder(String estimateTraceId, String productCategory, String phone) {
        checkEnabled();
        if (isBlank(estimateTraceId)) {
            throw new DidiMcpException("缺少 estimate_trace_id");
        }
        if (isBlank(productCategory)) {
            throw new DidiMcpException("缺少 product_category");
        }

        ObjectNode args = objectMapper.createObjectNode();
        args.put("estimate_trace_id", estimateTraceId);
        args.put("product_category", productCategory);
        if (phone != null && !phone.isBlank()) {
            args.put("caller_car_phone", phone);
        }

        JsonNode result = callTool("taxi_create_order", args);

        if (!result.path("success").asBoolean(true)) {
            String msg = result.path("message").asText("下单失败");
            throw new DidiMcpException(msg);
        }

        JsonNode data = result.path("structuredContent");
        if (data.isMissingNode() || data.isNull()) {
            data = result.path("data");
        }
        String orderId = data.path("orderId").asText(data.path("order_id").asText(""));
        String status = data.path("status").asText("已下单");

        JsonNode from = data.path("from");
        JsonNode to = data.path("to");
        String fromName = from.path("name").asText("");
        String toName = to.path("name").asText("");

        return """
                ✅ 订单已创建

                订单号：%s
                出发地：%s
                目的地：%s
                状态：%s

                司机接单后将在滴滴 App 内通知，请保持手机畅通。"""
                .formatted(orderId, fromName, toName, status);
    }

    /**
     * 查询订单状态（Pro 权限）。
     */
    public String queryOrder(String orderId) {
        checkEnabled();

        ObjectNode args = objectMapper.createObjectNode();
        args.put("order_id", orderId);

        JsonNode result = callTool("taxi_query_order", args);
        JsonNode data = result.path("data");

        return """
                订单号：%s
                状态：%s
                司机：%s
                车牌号：%s
                预计到达：%s"""
                .formatted(
                        orderId,
                        data.path("status").asText("查询中"),
                        data.path("driver_name").asText("—"),
                        data.path("car_plate").asText("—"),
                        data.path("eta").asText("—"));
    }

    /**
     * 取消订单（Pro 权限）。
     */
    public String cancelOrder(String orderId) {
        checkEnabled();

        ObjectNode args = objectMapper.createObjectNode();
        args.put("order_id", orderId);

        JsonNode result = callTool("taxi_cancel_order", args);

        return """
                订单号：%s
                状态：%s

                ✅ 订单已取消。"""
                .formatted(orderId, result.path("data").path("status").asText("已取消"));
    }

    // ──────────────────── MCP JSON-RPC 通信 ────────────────────

    /**
     * 启动时获取 MCP 工具列表及参数 schema。
     */
    private void discoverTools() {
        try {
            ObjectNode request = objectMapper.createObjectNode();
            request.put("jsonrpc", "2.0");
            request.put("method", "tools/list");
            request.put("id", 1);

            ResponseEntity<String> response = postJson(request);
            JsonNode root = objectMapper.readTree(response.getBody());
            JsonNode tools = root.path("result").path("tools");
            if (tools.isArray()) {
                for (JsonNode tool : tools) {
                    String name = tool.path("name").asText("");
                    JsonNode inputSchema = tool.path("inputSchema");
                    JsonNode required = inputSchema.path("required");
                    JsonNode properties = inputSchema.path("properties");
                    if ("taxi_estimate".equals(name) || "wyc_estimate".equals(name)
                            || name.contains("estimate")) {
                        log.info("滴滴 MCP Tool: {} required={} properties={}",
                                name, required, properties);
                    }
                }
            } else {
                log.info("滴滴 MCP tools/list 响应: {}", response.getBody().substring(0,
                        Math.min(500, response.getBody().length())));
            }
        } catch (Exception e) {
            log.warn("滴滴 MCP tools/list 失败: {}", e.getMessage());
        }
    }

    /**
     * 调用 MCP tool: tools/call。
     */
    JsonNode callTool(String toolName, ObjectNode arguments) {
        long started = System.nanoTime();
        ObjectNode request = objectMapper.createObjectNode();
        request.put("jsonrpc", "2.0");
        request.put("method", "tools/call");
        request.put("id", System.currentTimeMillis());
        ObjectNode params = request.putObject("params");
        params.put("name", toolName);
        params.set("arguments", arguments);

        try {
            log.info("滴滴 MCP 请求: {} args={}", toolName, arguments);
            ResponseEntity<String> response = postJson(request);
            JsonNode root = objectMapper.readTree(response.getBody());

            JsonNode error = root.path("error");
            if (!error.isMissingNode()) {
                String errMsg = error.path("message").asText("MCP 调用失败");
                String errCode = error.path("code").asText("");
                String errData = error.toString();
                log.warn("滴滴 MCP 错误: tool={} ms={} code={} message={} rawError={} responseBody={}",
                        toolName,
                        (System.nanoTime() - started) / 1_000_000,
                        errCode, errMsg, errData,
                        response.getBody().length() > 500
                                ? response.getBody().substring(0, 500)
                                : response.getBody());
                throw new DidiMcpException(errMsg + (errCode.isBlank() ? "" : " (code=" + errCode + ")"));
            }

            JsonNode mcpResult = root.path("result");
            JsonNode structuredContent = mcpResult.path("structuredContent");

            JsonNode parsedContent = null;
            JsonNode contentArray = mcpResult.path("content");
            if (contentArray.isArray()) {
                for (JsonNode item : contentArray) {
                    if ("text".equals(item.path("type").asText("")) && item.has("text")) {
                        String text = item.path("text").asText("");
                        if (!text.isBlank()) {
                            log.info("LATENCY stage=didi_mcp didiMcpMs={} tool={} textLen={}",
                                    (System.nanoTime() - started) / 1_000_000, toolName, text.length());
                            try {
                                parsedContent = objectMapper.readTree(text);
                            } catch (Exception jsonEx) {
                                log.debug("滴滴 MCP 返回非 JSON 文本: {}",
                                        text.substring(0, Math.min(100, text.length())));
                                ObjectNode wrapper = objectMapper.createObjectNode();
                                wrapper.put("_text", text);
                                parsedContent = wrapper;
                            }
                            break;
                        }
                    }
                }
            }

            ObjectNode merged = objectMapper.createObjectNode();
            if (parsedContent != null && parsedContent.isObject()) {
                merged = (ObjectNode) parsedContent.deepCopy();
            } else if (parsedContent != null && parsedContent.isArray()) {
                merged.set("items", parsedContent);
            } else if (parsedContent != null) {
                merged.set("value", parsedContent);
            }
            if (!structuredContent.isMissingNode() && !structuredContent.isNull()) {
                merged.set("structuredContent", structuredContent);
            }
            return merged;
        } catch (DidiMcpException e) {
            throw e;
        } catch (Exception e) {
            throw new DidiMcpException("滴滴 MCP 调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 地址→经纬度：调用 maps_textsearch。
     * 失败时自动用更短的关键词重试。
     */
    private JsonNode geocode(String address) {
        Optional<double[]> pinned = DidiLandmarks.pinnedCoordinates(address);
        if (pinned.isPresent()) {
            double[] coords = pinned.get();
            log.info("滴滴 geocode 使用地标固定坐标: {} → {},{}", address, coords[0], coords[1]);
            return toLocationNode(String.valueOf(coords[0]), String.valueOf(coords[1]));
        }

        // 沙箱 maps_textsearch 常返回北京固定坐标，直接走高德
        if (isSandboxMode() && amapService != null) {
            JsonNode amap = geocodeViaAmapFallback(address);
            if (amap != null) {
                log.info("沙箱 geocode 走高德: {}", address);
                return amap;
            }
        }

        for (String keyword : DidiLandmarks.geocodeKeywordVariants(address)) {
            try {
                JsonNode location = geocodeOnce(keyword);
                if (!keyword.equals(address)) {
                    log.info("滴滴 geocode 重试成功: {} → {}", address, keyword);
                }
                return location;
            } catch (DidiMcpException e) {
                log.debug("滴滴 geocode 失败 keyword={}: {}", keyword, e.getMessage());
            }
        }

        JsonNode fallback = geocodeViaAmapFallback(address);
        if (fallback != null) {
            return fallback;
        }

        throw new DidiMcpException("未找到地址：" + address);
    }

    private JsonNode geocodeViaAmapFallback(String address) {
        if (amapService == null) {
            return null;
        }
        for (String city : DidiLandmarks.geocodeCityCandidates(address)) {
            for (String query : DidiLandmarks.geocodeKeywordVariants(address)) {
                JsonNode location = geocodeViaAmapOnce(query, city);
                if (location != null && isPlausibleForAddress(location, query.isBlank() ? address : query)) {
                    log.info("滴滴 geocode 降级高德成功: {} city={} → {},{}",
                            address, city,
                            location.path("lng").asDouble(), location.path("lat").asDouble());
                    return location;
                }
            }
        }
        return null;
    }

    private JsonNode geocodeViaAmapOnce(String address, String city) {
        try {
            AmapOutcome outcome = amapService.geocode(address, city);
            if (!outcome.ok()) {
                return null;
            }
            Matcher matcher = AMAP_COORD.matcher(outcome.text());
            if (matcher.find()) {
                return toLocationNode(matcher.group(1), matcher.group(2));
            }
        } catch (Exception e) {
            log.debug("高德 geocode 失败: address={} city={} — {}", address, city, e.getMessage());
        }
        return null;
    }

    private boolean isSandboxMode() {
        return mcpUrl != null && mcpUrl.contains("sandbox");
    }

    private JsonNode geocodeOnce(String address) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("keywords", address);
        args.put("city", extractCity(address));
        JsonNode result = callTool("maps_textsearch", args);
        JsonNode location = extractBestLocation(result, address);
        if (location != null && isPlausibleForAddress(location, address)) {
            return location;
        }
        if (location != null) {
            log.warn("滴滴 geocode 坐标与城市不符，丢弃: address={} lng={} lat={}",
                    address, location.path("lng").asDouble(), location.path("lat").asDouble());
        }
        throw new DidiMcpException("未找到地址：" + address);
    }

    /**
     * 从 maps_textsearch 多条 POI 中选取与关键词最匹配的一条（避免首条命中龙井村等子 POI）。
     */
    private JsonNode extractBestLocation(JsonNode result, String keyword) {
        List<PoiCandidate> candidates = collectPoiCandidates(result);
        if (!candidates.isEmpty()) {
            PoiCandidate best = candidates.stream()
                    .max(Comparator.comparingInt(c -> scorePoi(c, keyword)))
                    .orElse(candidates.getFirst());
            log.info("滴滴 geocode 选中 POI: keyword={} name={} lng={} lat={} score={}",
                    keyword, best.displayName(), best.lng(), best.lat(), scorePoi(best, keyword));
            return toLocationNode(String.valueOf(best.lng()), String.valueOf(best.lat()));
        }
        if (result != null && result.has("_text")) {
            JsonNode fromText = locationFromText(result.path("_text").asText(""));
            if (fromText != null) {
                return fromText;
            }
        }
        if (result != null && result.isArray() && !result.isEmpty()) {
            return locationFromPoiNode(result.get(0));
        }
        return null;
    }

    private static int scorePoi(PoiCandidate poi, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return 0;
        }
        String name = poi.displayName() == null ? "" : poi.displayName();
        String kw = keyword.trim();
        int score = 0;
        if (name.equals(kw)) {
            score += 100;
        } else if (name.contains(kw) || kw.contains(name)) {
            score += 75;
        }
        if (kw.contains("风景名胜") && name.contains("风景名胜")) {
            score += 40;
        }
        if (kw.contains("西湖") && name.contains("西湖")) {
            score += 25;
        }
        if (kw.contains("阿里巴巴") && name.contains("阿里巴巴")) {
            score += 25;
        }
        if (kw.contains("高桥云港") && name.contains("高桥云港")) {
            score += 25;
        }
        if (kw.contains("风景名胜") && (name.contains("龙井") || name.contains("茶村"))) {
            score -= 60;
        }
        if (kw.contains("西湖") && !kw.contains("龙井") && name.contains("龙井")) {
            score -= 50;
        }
        return score;
    }

    private List<PoiCandidate> collectPoiCandidates(JsonNode result) {
        List<PoiCandidate> candidates = new ArrayList<>();
        if (result == null || result.isMissingNode()) {
            return candidates;
        }
        collectPoiCandidatesFromNode(result, candidates);
        if (result.has("_text")) {
            JsonNode parsed = tryParseJson(result.path("_text").asText(""));
            if (parsed != null) {
                collectPoiCandidatesFromNode(parsed, candidates);
            }
        }
        return candidates;
    }

    private void collectPoiCandidatesFromNode(JsonNode node, List<PoiCandidate> candidates) {
        if (node.isArray()) {
            for (JsonNode item : node) {
                addPoiCandidate(item, candidates);
            }
            return;
        }
        for (String arrayField : List.of("items", "value", "data")) {
            JsonNode arrayNode = node.path(arrayField);
            if (arrayNode.isArray()) {
                for (JsonNode item : arrayNode) {
                    addPoiCandidate(item, candidates);
                }
            }
        }
        JsonNode pois = node.path("data").path("pois");
        if (!pois.isArray()) {
            pois = node.path("pois");
        }
        if (pois.isArray()) {
            for (JsonNode item : pois) {
                addPoiCandidate(item, candidates);
            }
        }
    }

    private void addPoiCandidate(JsonNode poi, List<PoiCandidate> candidates) {
        JsonNode location = locationFromPoiNode(poi);
        if (location == null) {
            return;
        }
        String name = firstText(poi, "display_name", "name", "address_all", "address");
        String address = firstText(poi, "address_all", "address");
        candidates.add(new PoiCandidate(
                name,
                address,
                location.path("lng").asDouble(),
                location.path("lat").asDouble()));
    }

    /**
     * maps_textsearch 候选 POI（内部）。
     */
    private record PoiCandidate(String displayName, String address, double lng, double lat) {
    }

    /**
     * 从 maps_textsearch 响应中提取首个 POI 经纬度（兼容 JSON 与纯文本包装）。
     */
    private JsonNode extractLocation(JsonNode result) {
        return extractBestLocation(result, "");
    }

    /**
     * 校验 geocode 结果是否与地址所在城市大致吻合（沙箱常返回北京固定坐标）。
     */
    private static boolean isPlausibleForAddress(JsonNode location, String address) {
        if (location == null || address == null || address.isBlank()) {
            return false;
        }
        double lng = location.path("lng").asDouble(Double.NaN);
        double lat = location.path("lat").asDouble(Double.NaN);
        if (Double.isNaN(lng) || Double.isNaN(lat)) {
            return false;
        }
        String city = extractCityShort(address);
        return coordsMatchCity(lng, lat, city);
    }

    /** 高德 city 参数用短名，如「杭州」；地标无城市时按 {@link DidiLandmarks} 推断 */
    private static String extractCityShort(String address) {
        return DidiLandmarks.inferCityOrDefault(address);
    }
    private static boolean coordsMatchCity(double lng, double lat, String city) {
        return switch (city) {
            case "北京" -> inBox(lng, lat, 115.7, 117.4, 39.4, 41.1);
            case "上海" -> inBox(lng, lat, 120.8, 122.0, 30.7, 31.9);
            case "广州" -> inBox(lng, lat, 112.9, 114.0, 22.5, 23.9);
            case "深圳" -> inBox(lng, lat, 113.7, 114.6, 22.4, 22.9);
            case "杭州" -> inBox(lng, lat, 119.0, 120.5, 29.9, 30.6);
            case "南京" -> inBox(lng, lat, 118.3, 119.2, 31.7, 32.3);
            case "武汉" -> inBox(lng, lat, 113.8, 115.1, 30.0, 31.0);
            case "成都" -> inBox(lng, lat, 103.8, 104.5, 30.4, 31.0);
            case "重庆" -> inBox(lng, lat, 106.0, 107.0, 29.0, 30.2);
            case "西安" -> inBox(lng, lat, 108.6, 109.4, 33.8, 34.6);
            case "苏州" -> inBox(lng, lat, 120.2, 121.0, 30.9, 32.0);
            case "天津" -> inBox(lng, lat, 116.7, 118.0, 38.8, 40.0);
            default -> true;
        };
    }

    private static boolean inBox(double lng, double lat,
                                 double lngMin, double lngMax, double latMin, double latMax) {
        return lng >= lngMin && lng <= lngMax && lat >= latMin && lat <= latMax;
    }

    private JsonNode locationFromPoiNode(JsonNode poi) {
        if (poi == null || poi.isMissingNode()) {
            return null;
        }
        JsonNode location = poi.path("location");
        if (!location.isMissingNode()) {
            JsonNode parsed = parseLocationNode(location);
            if (parsed != null) {
                return parsed;
            }
        }
        double lng = poi.path("lng").asDouble(Double.NaN);
        double lat = poi.path("lat").asDouble(Double.NaN);
        if (!Double.isNaN(lng) && !Double.isNaN(lat)) {
            return toLocationNode(String.valueOf(lng), String.valueOf(lat));
        }
        return null;
    }

    private JsonNode locationFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher locationMatcher = LOCATION_PAIR.matcher(text);
        if (locationMatcher.find()) {
            return toLocationNode(locationMatcher.group(1), locationMatcher.group(2));
        }
        Matcher lngLatMatcher = LNG_LAT_PAIR.matcher(text);
        if (lngLatMatcher.find()) {
            return toLocationNode(lngLatMatcher.group(1), lngLatMatcher.group(2));
        }
        return null;
    }

    private JsonNode parseLocationNode(JsonNode location) {
        if (location.isTextual()) {
            String[] parts = location.asText("").split(",");
            if (parts.length == 2) {
                return toLocationNode(parts[0].trim(), parts[1].trim());
            }
        }
        double lng = location.path("lng").asDouble(Double.NaN);
        double lat = location.path("lat").asDouble(Double.NaN);
        if (!Double.isNaN(lng) && !Double.isNaN(lat)) {
            return toLocationNode(String.valueOf(lng), String.valueOf(lat));
        }
        return null;
    }

    private JsonNode toLocationNode(String lng, String lat) {
        ObjectNode loc = objectMapper.createObjectNode();
        loc.put("lng", Double.parseDouble(lng));
        loc.put("lat", Double.parseDouble(lat));
        return loc;
    }

    private JsonNode tryParseJson(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (Exception ignored) {
            int objStart = text.indexOf('{');
            int objEnd = text.lastIndexOf('}');
            if (objStart >= 0 && objEnd > objStart) {
                try {
                    return objectMapper.readTree(text.substring(objStart, objEnd + 1));
                } catch (Exception ignoredAgain) {
                    // fall through
                }
            }
            int arrStart = text.indexOf('[');
            int arrEnd = text.lastIndexOf(']');
            if (arrStart >= 0 && arrEnd > arrStart) {
                try {
                    return objectMapper.readTree(text.substring(arrStart, arrEnd + 1));
                } catch (Exception ignoredAgain) {
                    return null;
                }
            }
            return null;
        }
    }

    private static JsonNode firstArray(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode candidate = node.path(fieldName);
            if (candidate.isArray() && !candidate.isEmpty()) {
                return candidate;
            }
        }
        return node.path(fieldNames[0]);
    }

    private static String firstText(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            String value = node.path(fieldName).asText("");
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private ResponseEntity<String> postJson(ObjectNode body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.ACCEPT, "application/json; charset=utf-8");
        return restTemplate.exchange(
                URI.create(mcpUrl), HttpMethod.POST,
                new HttpEntity<>(body.toString(), headers), String.class);
    }

    /** 滴滴 maps_textsearch 要求完整城市名，如「杭州市」 */
    private static String extractCity(String address) {
        String shortCity = extractCityShort(address);
        return shortCity.endsWith("市") ? shortCity : shortCity + "市";
    }

    private void checkEnabled() {
        if (!enabled) {
            throw new DidiMcpException("滴滴打车未启用（didi.enabled=false）");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }

    /**
     * 滴滴 MCP 调用异常。
     */
    public static class DidiMcpException extends RuntimeException {
        public DidiMcpException(String message) {
            super(message);
        }

        public DidiMcpException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
