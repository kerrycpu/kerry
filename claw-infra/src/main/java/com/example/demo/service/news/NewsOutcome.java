package com.example.demo.service.news;

/**
 * 新闻查询结果。
 */
public record NewsOutcome(String text, String errorMessage) {

    public static NewsOutcome success(String text) {
        return new NewsOutcome(text, null);
    }

    public static NewsOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：新闻查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new NewsOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
