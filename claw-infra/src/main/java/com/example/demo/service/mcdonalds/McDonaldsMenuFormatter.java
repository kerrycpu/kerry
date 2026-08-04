package com.example.demo.service.mcdonalds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 麦当劳菜单 MCP 响应格式化（用户可读，禁止直接回传 JSON）。
 */
public final class McDonaldsMenuFormatter {

    private static final int MAX_ITEMS_PER_CATEGORY = 8;
    private static final int MAX_CATEGORIES = 8;

    private McDonaldsMenuFormatter() {
    }

    /**
     * 将菜单 MCP 载荷格式化为可读文本；无法解析时返回友好降级文案（绝不回传整段 JSON）。
     *
     * @param rawText      MCP 已提取文本（可能仍是 JSON 字符串）
     * @param rawJson      原始 JSON
     * @param objectMapper JSON
     * @return 可读菜单摘要
     */
    public static String format(String rawText, String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractDataNode(rawJson, objectMapper);
        if (data == null || data.isMissingNode()) {
            data = extractDataNode(rawText, objectMapper);
        }
        if (data == null || data.isMissingNode()) {
            return fallbackWithoutJson(rawText);
        }
        JsonNode categories = data.path("categories");
        JsonNode meals = data.path("meals");
        if (!categories.isArray() || categories.isEmpty()) {
            return fallbackWithoutJson(rawText);
        }

        StringBuilder sb = new StringBuilder("当前门店菜单（摘要）：");
        int categoryCount = 0;
        int totalItems = 0;
        for (JsonNode category : categories) {
            if (categoryCount >= MAX_CATEGORIES) {
                sb.append("\n…（更多分类已省略，可直接说想点的餐品名）");
                break;
            }
            String categoryName = textOr(category, "name", "未命名分类");
            StringBuilder items = new StringBuilder();
            JsonNode mealCodes = category.path("meals");
            int itemCount = 0;
            if (mealCodes.isArray()) {
                for (JsonNode mealRef : mealCodes) {
                    if (itemCount >= MAX_ITEMS_PER_CATEGORY) {
                        items.append("\n  · …");
                        break;
                    }
                    String line = formatMealLine(mealRef, meals);
                    if (line == null || line.isBlank()) {
                        continue;
                    }
                    items.append("\n  · ").append(line);
                    itemCount++;
                    totalItems++;
                }
            }
            if (itemCount == 0) {
                continue;
            }
            sb.append("\n\n【").append(categoryName).append("】").append(items);
            categoryCount++;
        }
        if (totalItems == 0) {
            return "已获取门店菜单，请直接说想点的餐品，例如「麦辣鸡腿堡」「可乐」。";
        }
        sb.append("\n\n直接说餐品名即可点单；说「选好了」去结算。");
        return sb.toString().trim();
    }

    /**
     * 文本是否像未处理的菜单 JSON（含 categories）。
     *
     * @param text 待检测文本
     * @return true 表示应再格式化
     */
    public static boolean looksLikeRawMenuJson(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String t = text.trim();
        return t.startsWith("{") && t.contains("\"categories\"");
    }

    private static String formatMealLine(JsonNode mealRef, JsonNode meals) {
        String code = mealRef.path("code").asText("").trim();
        JsonNode meal = (code.isBlank() || meals == null || !meals.isObject())
                ? null
                : meals.path(code);
        String name = "";
        String price = "";
        if (meal != null && !meal.isMissingNode() && !meal.isNull()) {
            name = textOr(meal, "name", "");
            price = firstNonBlank(
                    textOr(meal, "currentPrice", ""),
                    textOr(meal, "price", ""),
                    textOr(meal, "comboPrice", ""));
        }
        if (name.isBlank()) {
            name = textOr(mealRef, "name", "");
        }
        if (name.isBlank()) {
            name = firstTag(mealRef);
        }
        if (name.isBlank()) {
            return null;
        }
        if (!price.isBlank()) {
            return name + " ￥" + price;
        }
        return name;
    }

    private static String firstTag(JsonNode mealRef) {
        JsonNode tags = mealRef.path("tags");
        if (!tags.isArray() || tags.isEmpty()) {
            return "";
        }
        String tag = tags.get(0).asText("").trim();
        // 标签多为营销语，单独展示意义有限；仅在无品名时作弱提示
        return tag.isBlank() ? "" : tag;
    }

    private static String fallbackWithoutJson(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "暂时无法展示菜单，请直接说想点的餐品名称。";
        }
        if (looksLikeRawMenuJson(rawText)) {
            return "已获取门店菜单，请直接说想点的餐品，例如「麦辣鸡腿堡」「可乐」。";
        }
        String cleaned = McDonaldsUserReplyFormatter.stripTechnicalNoise(rawText);
        if (cleaned.isBlank() || looksLikeRawMenuJson(cleaned)) {
            return "已获取门店菜单，请直接说想点的餐品，例如「麦辣鸡腿堡」「可乐」。";
        }
        return cleaned;
    }

    private static JsonNode extractDataNode(String raw, ObjectMapper objectMapper) {
        if (raw == null || raw.isBlank() || objectMapper == null) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(raw.trim());
            if (root.has("_structured")) {
                JsonNode data = root.path("_structured").path("data");
                if (isMenuData(data)) {
                    return data;
                }
            }
            if (root.has("data")) {
                JsonNode data = root.get("data");
                if (data != null && data.isTextual()) {
                    JsonNode nested = objectMapper.readTree(data.asText(""));
                    if (isMenuData(nested.path("data"))) {
                        return nested.path("data");
                    }
                    if (isMenuData(nested)) {
                        return nested;
                    }
                } else if (isMenuData(data)) {
                    return data;
                }
            }
            if (root.has("_text")) {
                String text = root.path("_text").asText("");
                JsonNode embedded = tryParseEmbedded(text, objectMapper);
                if (embedded != null) {
                    return embedded;
                }
            }
            if (isMenuData(root)) {
                return root;
            }
            // 整段就是 categories JSON 字符串被包在 text 里
            if (root.isTextual()) {
                return tryParseEmbedded(root.asText(""), objectMapper);
            }
        } catch (Exception ignored) {
            return tryParseEmbedded(raw, objectMapper);
        }
        return null;
    }

    private static JsonNode tryParseEmbedded(String text, ObjectMapper objectMapper) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode parsed = objectMapper.readTree(text.substring(start, end + 1));
            if (isMenuData(parsed.path("data"))) {
                return parsed.path("data");
            }
            return isMenuData(parsed) ? parsed : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isMenuData(JsonNode node) {
        return node != null && !node.isMissingNode() && !node.isNull()
                && node.path("categories").isArray()
                && !node.path("categories").isEmpty();
    }

    private static String textOr(JsonNode node, String field, String defaultValue) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return defaultValue;
        }
        String v = node.path(field).asText("");
        return v == null || v.isBlank() ? defaultValue : v.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
