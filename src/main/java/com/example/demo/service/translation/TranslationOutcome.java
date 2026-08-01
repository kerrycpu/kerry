package com.example.demo.service.translation;

/**
 * 翻译结果。
 */
public record TranslationOutcome(String text, String errorMessage) {

    public static TranslationOutcome success(String text) {
        return new TranslationOutcome(text, null);
    }

    public static TranslationOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：翻译失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new TranslationOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
