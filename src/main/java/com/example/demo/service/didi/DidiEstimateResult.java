package com.example.demo.service.didi;

import java.util.Map;

/**
 * 滴滴估价结果（含下单所需的 traceId 与车型映射）。
 *
 * @param text                      给用户看的格式化文本
 * @param traceId                   estimate_trace_id
 * @param productCategoriesByName   车型名 → productCategory
 */
public record DidiEstimateResult(
        String text,
        String traceId,
        Map<String, String> productCategoriesByName) {
}
