package com.example.demo.agent.memory;

import java.util.Map;
import java.util.Optional;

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
 */
public record PendingDidiRide(
        String origin,
        String destination,
        String originLat,
        String originLng,
        String destLat,
        String destLng,
        String estimateTraceId,
        Map<String, String> productCategoriesByName) {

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

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
