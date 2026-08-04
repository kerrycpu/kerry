package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import com.example.demo.service.mcdonalds.McDonaldsMenuFormatter;
import com.example.demo.service.mcdonalds.McDonaldsUserReplyFormatter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 MCP 菜单响应解析全量餐品列表（兼容 JSON、_structured 与 markdown）。
 */
public final class McDonaldsMealCatalog {

    private static final Pattern MARKDOWN_PRICE_ITEM = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z0-9【】\\[\\]()（）·]+?)\\s*¥\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern EMBEDDED_MEAL_CODE = Pattern.compile("\"code\"\\s*:\\s*\"(\\d+)\"");

    private McDonaldsMealCatalog() {
    }

    /**
     * 解析菜单 JSON 为餐品列表（去重保序）。
     *
     * @param menuRawJson  菜单 rawJson
     * @param objectMapper JSON
     * @return 餐品列表
     */
    public static List<McDonaldsMealOption> loadAll(String menuRawJson, ObjectMapper objectMapper) {
        JsonNode data = extractData(menuRawJson, objectMapper);
        List<McDonaldsMealOption> fromJson = parseStructuredData(data);
        if (!fromJson.isEmpty()) {
            return fromJson;
        }
        String text = unwrapText(menuRawJson, objectMapper);
        List<McDonaldsMealOption> fromMarkdown = parseMarkdownMenu(text);
        if (!fromMarkdown.isEmpty()) {
            return fromMarkdown;
        }
        return List.of();
    }

    /**
     * 提取菜单展示文本（可读摘要，禁止直接回传 categories JSON）。
     *
     * @param menuRawJson  菜单 rawJson
     * @param objectMapper JSON
     * @return 展示文本
     */
    public static String displayText(String menuRawJson, ObjectMapper objectMapper) {
        String text = unwrapText(menuRawJson, objectMapper);
        if (McDonaldsMenuFormatter.looksLikeRawMenuJson(text)
                || McDonaldsMenuFormatter.looksLikeRawMenuJson(menuRawJson)
                || text == null || text.isBlank()) {
            return McDonaldsMenuFormatter.format(text, menuRawJson, objectMapper);
        }
        // markdown 等人可读正文可直接用，仍去掉技术噪声
        return McDonaldsUserReplyFormatter.stripTechnicalNoise(text);
    }

    private static List<McDonaldsMealOption> parseStructuredData(JsonNode data) {
        if (data == null || data.isMissingNode() || data.isNull()) {
            return List.of();
        }
        JsonNode categories = data.path("categories");
        JsonNode meals = data.path("meals");
        Map<String, McDonaldsMealOption> dedup = new LinkedHashMap<>();
        if (categories.isArray()) {
            for (JsonNode category : categories) {
                JsonNode refs = category.path("meals");
                if (!refs.isArray()) {
                    continue;
                }
                for (JsonNode ref : refs) {
                    String code = ref.path("code").asText("");
                    if (code.isBlank() || dedup.containsKey(code)) {
                        continue;
                    }
                    JsonNode meal = meals.path(code);
                    dedup.put(code, new McDonaldsMealOption(
                            code,
                            meal.path("name").asText(code),
                            meal.path("currentPrice").asText("")));
                }
            }
        }
        if (meals.isObject()) {
            meals.propertyStream().forEach(entry -> {
                if (!dedup.containsKey(entry.getKey())) {
                    JsonNode meal = entry.getValue();
                    dedup.put(entry.getKey(), new McDonaldsMealOption(
                            entry.getKey(),
                            meal.path("name").asText(entry.getKey()),
                            meal.path("currentPrice").asText("")));
                }
            });
        }
        return new ArrayList<>(dedup.values());
    }

    private static List<McDonaldsMealOption> parseMarkdownMenu(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        Map<String, McDonaldsMealOption> dedup = new LinkedHashMap<>();
        List<String> codes = new ArrayList<>();
        Matcher codeMatcher = EMBEDDED_MEAL_CODE.matcher(text);
        while (codeMatcher.find()) {
            codes.add(codeMatcher.group(1));
        }
        Matcher itemMatcher = MARKDOWN_PRICE_ITEM.matcher(text);
        int idx = 0;
        while (itemMatcher.find()) {
            String name = cleanName(itemMatcher.group(1));
            String price = itemMatcher.group(2);
            if (name.isBlank() || name.length() < 2) {
                continue;
            }
            String code = idx < codes.size() ? codes.get(idx) : "md-" + name.hashCode();
            dedup.putIfAbsent(code, new McDonaldsMealOption(code, name, price));
            idx++;
        }
        return new ArrayList<>(dedup.values());
    }

    private static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        return name.replaceAll("^[\\s·\\-*•]+", "")
                .replaceAll("[，,]$", "")
                .trim();
    }

    private static String unwrapText(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root.has("_text")) {
                return root.path("_text").asText("");
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "";
    }

    private static JsonNode extractData(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root.has("_structured")) {
                JsonNode data = root.path("_structured").path("data");
                if (!data.isMissingNode() && !data.isNull()) {
                    return data;
                }
            }
            if (root.has("data")) {
                JsonNode data = root.get("data");
                return data.isTextual() ? objectMapper.readTree(data.asText("")).path("data") : data;
            }
            if (root.has("_text")) {
                String text = root.path("_text").asText("");
                JsonNode embedded = tryParseEmbeddedJson(text, objectMapper);
                if (embedded != null) {
                    return embedded;
                }
            }
            if (root.path("categories").isArray()) {
                return root;
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static JsonNode tryParseEmbeddedJson(String text, ObjectMapper objectMapper) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode parsed = objectMapper.readTree(text.substring(start, end + 1));
            if (parsed.has("data")) {
                return parsed.get("data");
            }
            return parsed.path("categories").isArray() ? parsed : null;
        } catch (Exception e) {
            return null;
        }
    }
}
