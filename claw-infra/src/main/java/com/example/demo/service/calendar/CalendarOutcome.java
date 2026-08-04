package com.example.demo.service.calendar;

/**
 * 万年历查询结果。
 */
public record CalendarOutcome(String text, String errorMessage) {

    public static CalendarOutcome success(String text) {
        return new CalendarOutcome(text, null);
    }

    public static CalendarOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：万年历查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new CalendarOutcome("", normalized);
    }

    public boolean ok() {
        return errorMessage == null;
    }
}
