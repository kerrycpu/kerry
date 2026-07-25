package com.example.demo.service.train;

/**
 * 火车票查询结果。
 *
 * @param text         格式化余票文本；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record TrainQueryOutcome(String text, String errorMessage) {

    /**
     * @param text MCP 返回的格式化余票信息
     * @return 成功 outcome
     */
    public static TrainQueryOutcome success(String text) {
        return new TrainQueryOutcome(text, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static TrainQueryOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：火车票查询失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new TrainQueryOutcome("", normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
