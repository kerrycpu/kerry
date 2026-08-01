package com.example.demo.service.didi;

import java.util.Map;

/**
 * 滴滴打车查询结果。
 *
 * @param text                      格式化返回文本；失败时为空
 * @param errorMessage              失败原因，以「错误：」开头；成功时为 null
 * @param estimateTraceId           估价 traceId（仅 estimate 成功时有值）
 * @param productCategoriesByName   车型名 → productCategory（仅 estimate 成功时有值）
 */
public record DidiRideOutcome(
        String text,
        String errorMessage,
        String estimateTraceId,
        Map<String, String> productCategoriesByName) {

    /**
     * @param text 返回的打车信息
     * @return 成功 outcome
     */
    public static DidiRideOutcome success(String text) {
        return new DidiRideOutcome(text, null, null, Map.of());
    }

    /**
     * @param text       格式化估价文本
     * @param traceId    预估 traceId
     * @param categories 车型名 → productCategory
     * @return 估价成功 outcome
     */
    public static DidiRideOutcome estimateSuccess(
            String text, String traceId, Map<String, String> categories) {
        return new DidiRideOutcome(text, null, traceId, categories == null ? Map.of() : Map.copyOf(categories));
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static DidiRideOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：滴滴打车服务失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new DidiRideOutcome("", normalized, null, Map.of());
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
