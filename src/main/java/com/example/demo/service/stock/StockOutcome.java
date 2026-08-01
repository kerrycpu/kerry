package com.example.demo.service.stock;

/**
 * 股票行情查询结果。
 */
public record StockOutcome(String text, String errorMessage) {

    public static StockOutcome success(String text) {
        return new StockOutcome(text, null);
    }

    public static StockOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：股票查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new StockOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
