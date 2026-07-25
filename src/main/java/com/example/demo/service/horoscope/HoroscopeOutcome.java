package com.example.demo.service.horoscope;

/**
 * 星座运势单次调用结果。
 *
 * @param text         格式化文本；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record HoroscopeOutcome(String text, String errorMessage) {

    /**
     * @param text 成功返回的正文
     * @return 成功 outcome
     */
    public static HoroscopeOutcome success(String text) {
        return new HoroscopeOutcome(text, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static HoroscopeOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：星座运势查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new HoroscopeOutcome("", normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
