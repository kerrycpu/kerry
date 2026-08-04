package com.example.demo.service.express;

/**
 * 快递查询单次调用结果。
 *
 * @param text         格式化文本；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record ExpressOutcome(String text, String errorMessage) {

    /**
     * @param text 成功返回的正文
     * @return 成功 outcome
     */
    public static ExpressOutcome success(String text) {
        return new ExpressOutcome(text, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static ExpressOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：快递查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new ExpressOutcome("", normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
