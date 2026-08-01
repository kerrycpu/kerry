package com.example.demo.service.mcdonalds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 麦当劳菜单 MCP 响应格式化（便于 LLM/用户阅读）。
 */
public final class McDonaldsMenuFormatter {

    private static final int MAX_ITEMS_PER_CATEGORY = 8;
    private static final int MAX_CATEGORIES = 6;

    private McDonaldsMenuFormatter() {
    }

    /**
     * 将菜单 MCP 载荷格式化为可读文本；无法解析时返回原文。
     *
     * @param rawText  MCP 已格式化的文本
     * @param rawJson  原始 JSON
     * @param objectMapper JSON
     * @return 可读菜单摘要
     */
    public static String format(String rawText, String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractDataNode(rawJson, objectMapper);
        if (data == null || data.isMissingNode()) {
            return rawText == null || rawText.isBlank() ? "（未获取到菜单）" : rawText;
        }
        JsonNode categories = data.path("categories");
        JsonNode meals = data.path("meals");
        if (!categories.isArray() || categories.isEmpty()) {
            return rawText == null || rawText.isBlank() ? data.toString() : rawText;
        }

        StringBuilder sb = new StringBuilder("麦当劳菜单摘要：\n");
        int categoryCount = 0;
        for (JsonNode category : categories) {
            if (categoryCount >= MAX_CATEGORIES) {
                sb.append("\n…（更多分类已省略）");
                break;
            }
            String categoryName = category.path("name").asText("未命名分类");
            sb.append("\n【").append(categoryName).append("】\n");
            JsonNode mealCodes = category.path("meals");
            if (!mealCodes.isArray()) {
                continue;
            }
            int itemCount = 0;
            for (JsonNode mealRef : mealCodes) {
                if (itemCount >= MAX_ITEMS_PER_CATEGORY) {
                    sb.append("  …\n");
                    break;
                }
                String code = mealRef.path("code").asText("");
                JsonNode meal = meals.path(code);
                if (meal.isMissingNode() || meal.isNull()) {
                    continue;
                }
                String name = meal.path("name").asText(code);
                String price = meal.path("currentPrice").asText("");
                sb.append("  · ").append(name);
                if (!price.isBlank()) {
                    sb.append(" ￥").append(price);
                }
                sb.append('\n');
                itemCount++;
            }
            categoryCount++;
        }
        return sb.toString().trim();
    }

    private static JsonNode extractDataNode(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode data = root.path("data");
            if (!data.isMissingNode() && !data.isNull()) {
                return data;
            }
            if (root.has("_text")) {
                try {
                    JsonNode parsed = objectMapper.readTree(root.path("_text").asText(""));
                    return parsed.path("data");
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
