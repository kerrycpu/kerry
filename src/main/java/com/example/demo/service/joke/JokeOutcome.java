package com.example.demo.service.joke;

/**
 * 笑话查询结果。
 */
public record JokeOutcome(String text, String errorMessage) {

    public static JokeOutcome success(String text) {
        return new JokeOutcome(text, null);
    }

    public static JokeOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：笑话查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new JokeOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
