package com.example.demo.agent.tool;

import tools.jackson.databind.ObjectMapper;

/**
 * LLM Function Calling 参数 JSON 解析（如 {@code {"city":"北京"}}）。
 */
public final class ToolJson {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ToolJson() {}

    /**
     * 从 JSON 入参提取字段；非 JSON 时返回 trim 后的原字符串。
     *
     * @param input     LLM 传入的 arguments 字符串
     * @param fieldName JSON 字段名
     * @return 字段值或 fallback
     */
    public static String field(String input, String fieldName) {
        return field(input, fieldName, input != null ? input.trim() : "");
    }

    /**
     * 从 JSON 入参提取字段；非 JSON 或字段缺失时返回 defaultValue。
     */
    public static String field(String input, String fieldName, String defaultValue) {
        if (input == null) {
            return defaultValue;
        }
        String trimmed = input.trim();
        //防止传入的不是标准JSON，而是纯文本
        if (!trimmed.startsWith("{")) {
            return trimmed.isEmpty() ? defaultValue : trimmed;
        }
        try {
            //取文本中要提取的字段
            var node = JSON.readTree(trimmed).get(fieldName);
            //如果取出来结果为空，返回默认值
            if (node == null || node.isNull()) {
                return defaultValue;
            }
            //正常情况下返回结果中的文本
            return node.asText(defaultValue);
        } catch (Exception ignored) {
            //try/catch防止llm抽风，传错JSON，让程序能正常进行下去
            return defaultValue;
        }
    }
}
