package com.example.demo.service.mcdonalds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 将麦当劳 MCP 原始响应整理为微信用户可读的中文摘要（去掉 API 文档、couponId 等技术字段）。
 */
public final class McDonaldsUserReplyFormatter {

    private McDonaldsUserReplyFormatter() {
    }

    /**
     * 按工具名将 MCP 响应格式化为用户可读文本。
     *
     * @param toolName     MCP 工具名
     * @param text         初步格式化文本
     * @param rawJson      原始载荷 JSON
     * @param objectMapper JSON
     * @return 用户可读文本
     */
    public static String format(String toolName, String text, String rawJson, ObjectMapper objectMapper) {
        if (toolName == null) {
            return formatGeneric(text, rawJson, objectMapper);
        }
        return switch (toolName) {
            case "query-my-account" -> formatAccount(text, rawJson, objectMapper);
            case "auto-bind-coupons" -> formatBindCoupons(text);
            case "query-my-coupons", "available-coupons" -> formatCouponList(text);
            case "query-meals" -> McDonaldsMenuFormatter.format(text, rawJson, objectMapper);
            default -> formatGeneric(text, rawJson, objectMapper);
        };
    }

    /**
     * 通用展示：若像菜单 JSON 则格式化，否则去技术噪声。
     *
     * @param text         文本
     * @param rawJson      原始 JSON
     * @param objectMapper JSON
     * @return 用户可读文本
     */
    public static String formatGeneric(String text, String rawJson, ObjectMapper objectMapper) {
        if (McDonaldsMenuFormatter.looksLikeRawMenuJson(text)
                || McDonaldsMenuFormatter.looksLikeRawMenuJson(rawJson)) {
            return McDonaldsMenuFormatter.format(text, rawJson, objectMapper);
        }
        return stripTechnicalNoise(text);
    }

    /**
     * 格式化积分账户信息。
     */
    public static String formatAccount(String text, String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractDataNode(rawJson, objectMapper);
        if (data != null && data.has("availablePoint")) {
            StringBuilder sb = new StringBuilder("当前积分账户：");
            appendLine(sb, "可用积分", data.path("availablePoint").asText(""));
            appendLine(sb, "累计积分", data.path("accumulativePoint").asText(""));
            appendLine(sb, "冻结积分", data.path("frozenPoint").asText(""));
            appendLine(sb, "本月将过期", data.path("currentMouthExpirePoint").asText(""));
            appendLine(sb, "下月将过期", data.path("nextMouthExpirePoint").asText(""));
            return sb.toString().trim();
        }
        String cleaned = stripTechnicalNoise(text);
        if (cleaned.isBlank() || "（无返回内容）".equals(cleaned) || "请求成功".equals(cleaned)) {
            return "账号已验证，可以正常使用麦当劳服务。";
        }
        return cleaned;
    }

    /**
     * 格式化一键领券结果。
     *
     * @param text MCP 返回文本
     * @return 精简后的领券结果
     */
    public static String formatBindCoupons(String text) {
        if (text == null || text.isBlank()) {
            return "领券完成。";
        }
        String cleaned = stripTechnicalNoise(text);
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*•]?\\s*couponId[：:].*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*•]?\\s*couponCode[：:].*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*•]?\\s*图片[：:].*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*\\[图片\\]\\s*\\R?", "");
        cleaned = cleaned.replaceAll("\\n{3,}", "\n\n");
        return cleaned.trim();
    }

    /**
     * 格式化优惠券列表。
     *
     * @param text MCP 返回文本
     * @return 精简后的券列表
     */
    public static String formatCouponList(String text) {
        return formatBindCoupons(text);
    }

    /**
     * 去掉 MCP 面向 LLM 的英文说明块与技术字段行。
     *
     * @param text 原始文本
     * @return 清理后文本
     */
    public static String stripTechnicalNoise(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        String cleaned = text;
        cleaned = cleaned.replaceAll("(?is)API Response Information.*?(?=\\{|$)", "");
        cleaned = cleaned.replaceAll("(?m)^Response Structure.*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^Content-Type:.*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^Original Response.*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*]\\s*`?[a-zA-Z][a-zA-Z0-9_.]*`?\\s*[（(].*[)）].*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*]\\s*(code|message|datetime|traceId|success)\\b.*\\R?", "");
        cleaned = cleaned.replaceAll("<img[^>]*>", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*•]?\\s*couponId[：:].*\\R?", "");
        cleaned = cleaned.replaceAll("(?m)^\\s*[-*•]?\\s*couponCode[：:].*\\R?", "");
        cleaned = cleaned.replaceAll("\\n{3,}", "\n\n");
        return cleaned.trim();
    }

    private static void appendLine(StringBuilder sb, String label, String value) {
        if (value == null || value.isBlank() || "0".equals(value)) {
            return;
        }
        sb.append('\n').append('·').append(' ').append(label).append('：').append(value);
    }

    private static JsonNode extractDataNode(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root.has("data") && root.get("data").isObject()) {
                return root.get("data");
            }
            if (root.has("availablePoint")) {
                return root;
            }
            if (root.has("_text")) {
                try {
                    JsonNode parsed = objectMapper.readTree(root.path("_text").asText(""));
                    if (parsed.has("data")) {
                        return parsed.get("data");
                    }
                } catch (Exception ignored) {
                    return null;
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }
}
