package com.example.demo.service.kaiqiu;

/**
 * 开球网查询单次调用结果。
 *
 * @param text         格式化文本；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record KaiqiuOutcome(String text, String errorMessage) {

    /**
     * @param text 成功返回的正文
     * @return 成功 outcome
     */
    public static KaiqiuOutcome success(String text) {
        return new KaiqiuOutcome(text, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static KaiqiuOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：开球网查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new KaiqiuOutcome("", normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
