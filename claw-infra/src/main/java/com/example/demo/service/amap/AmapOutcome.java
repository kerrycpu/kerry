package com.example.demo.service.amap;

/**
 * 高德地图单次调用结果。
 *
 * @param text         格式化文本；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record AmapOutcome(String text, String errorMessage) {

    /**
     * @param text 成功返回的正文
     * @return 成功 outcome
     */
    public static AmapOutcome success(String text) {
        return new AmapOutcome(text, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static AmapOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：高德地图服务失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new AmapOutcome("", normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
