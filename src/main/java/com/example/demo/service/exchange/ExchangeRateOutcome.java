package com.example.demo.service.exchange;

/**
 * 汇率查询结果。
 */
public record ExchangeRateOutcome(String text, String errorMessage) {

    public static ExchangeRateOutcome success(String text) {
        return new ExchangeRateOutcome(text, null);
    }

    public static ExchangeRateOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：汇率查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new ExchangeRateOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
