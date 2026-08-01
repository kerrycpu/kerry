package com.example.demo.service.mcdonalds;

/**
 * 麦当劳 MCP 调用结果封装。
 *
 * @param text         成功时的可读文本或 JSON 摘要
 * @param errorMessage 失败时的错误信息
 * @param rawJson      原始 JSON（可选）
 */
public record McDonaldsOutcome(String text, String errorMessage, String rawJson) {

    /**
     * @param text 成功文本
     * @return 成功结果
     */
    public static McDonaldsOutcome ok(String text) {
        return new McDonaldsOutcome(text, null, null);
    }

    /**
     * @param text    成功文本
     * @param rawJson 原始 JSON
     * @return 成功结果
     */
    public static McDonaldsOutcome ok(String text, String rawJson) {
        return new McDonaldsOutcome(text, null, rawJson);
    }

    /**
     * @param error 错误信息
     * @return 失败结果
     */
    public static McDonaldsOutcome fail(String error) {
        return new McDonaldsOutcome(null, error, null);
    }

    /**
     * @return 是否成功
     */
    public boolean success() {
        return errorMessage == null || errorMessage.isBlank();
    }
}
