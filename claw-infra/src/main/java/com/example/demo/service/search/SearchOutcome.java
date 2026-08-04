package com.example.demo.service.search;

import java.util.List;

/**
 * 联网搜索单次调用结果：成功时 {@code errorMessage} 为 null。
 *
 * @param results      搜索结果；失败时为空列表
 * @param errorMessage 失败原因；成功时为 null
 */
public record SearchOutcome(List<SearchResult> results, String errorMessage) {

    /**
     * 构造成功结果。
     *
     * @param results 搜索结果列表
     * @return 无错误的 outcome
     */
    public static SearchOutcome success(List<SearchResult> results) {
        return new SearchOutcome(results, null);
    }

    /**
     * 构造失败结果。
     *
     * @param message 以「错误：」开头的提示
     * @return 带错误信息的 outcome
     */
    public static SearchOutcome failure(String message) {
        return new SearchOutcome(List.of(), message);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
