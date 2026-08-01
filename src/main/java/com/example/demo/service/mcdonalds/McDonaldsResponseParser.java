package com.example.demo.service.mcdonalds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 麦当劳 MCP 响应解析工具。
 */
public final class McDonaldsResponseParser {

    private static final Pattern STORE_CODE_IN_TEXT = Pattern.compile("\"storeCode\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern BE_CODE_IN_TEXT = Pattern.compile("\"beCode\"\\s*:\\s*\"([^\"]+)\"");

    private McDonaldsResponseParser() {
    }

    /**
     * 从 MCP 载荷 JSON 字符串解析第一家附近门店。
     *
     * @param rawJson    原始 JSON 字符串
     * @param objectMapper JSON
     * @return 门店引用
     */
    public static Optional<McDonaldsStoreRef> firstStore(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return Optional.empty();
        }
        try {
            return firstStore(objectMapper.readTree(rawJson));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * 从 MCP 载荷节点解析第一家附近门店。
     *
     * @param node 载荷节点
     * @return 门店引用
     */
    public static Optional<McDonaldsStoreRef> firstStore(JsonNode node) {
        if (node == null || node.isMissingNode()) {
            return Optional.empty();
        }
        JsonNode data = node.path("data");
        if (data.isArray() && !data.isEmpty()) {
            return storeFrom(data.get(0));
        }
        if (node.has("_text")) {
            return storeFromText(node.path("_text").asText(""));
        }
        return Optional.empty();
    }

    private static Optional<McDonaldsStoreRef> storeFrom(JsonNode storeNode) {
        if (storeNode == null || storeNode.isMissingNode()) {
            return Optional.empty();
        }
        String storeCode = storeNode.path("storeCode").asText("");
        if (storeCode.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new McDonaldsStoreRef(
                storeCode,
                storeNode.path("beCode").asText(""),
                storeNode.path("storeName").asText("")));
    }

    private static Optional<McDonaldsStoreRef> storeFromText(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher storeMatcher = STORE_CODE_IN_TEXT.matcher(text);
        if (!storeMatcher.find()) {
            return Optional.empty();
        }
        String storeCode = storeMatcher.group(1);
        Matcher beMatcher = BE_CODE_IN_TEXT.matcher(text);
        String beCode = beMatcher.find() ? beMatcher.group(1) : "";
        return Optional.of(new McDonaldsStoreRef(storeCode, beCode, ""));
    }
}
