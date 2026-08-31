package com.example.demo.agent.memory.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 最近一次滴滴估价上下文，供用户仅回复车型时复用 traceId 与 productCategory。
 *
 * @param origin                  出发地名称
 * @param destination             目的地名称
 * @param originLat               出发地纬度
 * @param originLng               出发地经度
 * @param destLat                 目的地纬度
 * @param destLng                 目的地经度
 * @param estimateTraceId         预估 traceId
 * @param productCategoriesByName 车型名 → productCategory
 * @param pricesByName            车型名 → 估价文案（如「66」）
 */
public record PendingDidiRide(
        String origin,
        String destination,
        String originLat,
        String originLng,
        String destLat,
        String destLng,
        String estimateTraceId,
        Map<String, String> productCategoriesByName,
        Map<String, String> pricesByName) {

    private static final Pattern PRICE_LINE = Pattern.compile("^[•·]\\s*(.+?)：\\s*(.+)$");

    /**
     * 兼容旧构造（无价格表）。
     *
     * @param origin                  出发地
     * @param destination             目的地
     * @param originLat               出发纬度
     * @param originLng               出发经度
     * @param destLat                 目的纬度
     * @param destLng                 目的经度
     * @param estimateTraceId         traceId
     * @param productCategoriesByName 车型映射
     */
    public PendingDidiRide(
            String origin,
            String destination,
            String originLat,
            String originLng,
            String destLat,
            String destLng,
            String estimateTraceId,
            Map<String, String> productCategoriesByName) {
        this(origin, destination, originLat, originLng, destLat, destLng,
                estimateTraceId, productCategoriesByName, Map.of());
    }

    /**
     * @return 是否具备完整起终点坐标
     */
    public boolean hasCoordinates() {
        return !isBlank(originLat) && !isBlank(originLng) && !isBlank(destLat) && !isBlank(destLng);
    }

    /**
     * @return 是否具备下单所需的 traceId
     */
    public boolean hasTraceId() {
        return !isBlank(estimateTraceId);
    }

    /**
     * 按用户选择的车型名解析 productCategory。
     *
     * @param carType 用户或 LLM 传入的车型名，如「特惠快车」
     * @return productCategory；无法匹配时 empty
     */
    public Optional<String> resolveProductCategory(String carType) {
        if (isBlank(carType) || productCategoriesByName == null || productCategoriesByName.isEmpty()) {
            return Optional.empty();
        }
        String trimmed = carType.trim();
        if (productCategoriesByName.containsKey(trimmed)) {
            return Optional.of(productCategoriesByName.get(trimmed));
        }
        for (Map.Entry<String, String> entry : productCategoriesByName.entrySet()) {
            String name = entry.getKey();
            if (name.equals(trimmed) || name.contains(trimmed) || trimmed.contains(name)) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }

    /**
     * 查询车型对应估价文案。
     *
     * @param carType 车型名
     * @return 估价；无则 empty
     */
    public Optional<String> resolvePrice(String carType) {
        if (isBlank(carType) || pricesByName == null || pricesByName.isEmpty()) {
            return Optional.empty();
        }
        String trimmed = carType.trim();
        if (pricesByName.containsKey(trimmed)) {
            return Optional.of(pricesByName.get(trimmed));
        }
        for (Map.Entry<String, String> entry : pricesByName.entrySet()) {
            String name = entry.getKey();
            if (name.equals(trimmed) || name.contains(trimmed) || trimmed.contains(name)) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }

    /**
     * 从估价展示文案解析「• 车型：价格」行。
     *
     * @param estimateText 估价返回文本
     * @return 车型 → 价格；解析失败时为空 Map
     */
    public static Map<String, String> parsePricesFromEstimateText(String estimateText) {
        if (estimateText == null || estimateText.isBlank()) {
            return Map.of();
        }
        Map<String, String> prices = new LinkedHashMap<>();
        for (String line : estimateText.split("\\R")) {
            Matcher matcher = PRICE_LINE.matcher(line.trim());
            if (!matcher.matches()) {
                continue;
            }
            String name = matcher.group(1).trim();
            String price = matcher.group(2).trim();
            if (!name.isEmpty() && !price.isEmpty()) {
                prices.put(name, price);
            }
        }
        return prices.isEmpty() ? Map.of() : Collections.unmodifiableMap(prices);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
