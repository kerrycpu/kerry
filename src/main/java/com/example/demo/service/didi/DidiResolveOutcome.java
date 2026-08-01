package com.example.demo.service.didi;

import java.util.List;

/**
 * 上下车点 POI 解析结果。
 *
 * @param text               展示给用户的确认文案
 * @param errorMessage       失败原因，以「错误：」开头；成功时为 null
 * @param origin             默认上车 POI
 * @param destination        默认下车 POI
 * @param originCandidates   上车候选（最多 3 条）
 * @param destinationCandidates 下车候选（最多 3 条）
 */
public record DidiResolveOutcome(
        String text,
        String errorMessage,
        DidiPoiCandidate origin,
        DidiPoiCandidate destination,
        List<DidiPoiCandidate> originCandidates,
        List<DidiPoiCandidate> destinationCandidates) {

    /**
     * @param text                确认文案
     * @param origin              默认上车点
     * @param destination         默认下车点
     * @param originCandidates    上车候选
     * @param destinationCandidates 下车候选
     * @return 成功 outcome
     */
    public static DidiResolveOutcome success(
            String text,
            DidiPoiCandidate origin,
            DidiPoiCandidate destination,
            List<DidiPoiCandidate> originCandidates,
            List<DidiPoiCandidate> destinationCandidates) {
        return new DidiResolveOutcome(
                text,
                null,
                origin,
                destination,
                originCandidates == null ? List.of() : List.copyOf(originCandidates),
                destinationCandidates == null ? List.of() : List.copyOf(destinationCandidates));
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static DidiResolveOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：POI 解析失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new DidiResolveOutcome(normalized, normalized, null, null, List.of(), List.of());
    }

    /**
     * @return 无错误时 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
