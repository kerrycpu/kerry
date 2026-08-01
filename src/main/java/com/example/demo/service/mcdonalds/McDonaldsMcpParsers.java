package com.example.demo.service.mcdonalds;

import com.example.demo.agent.skill.mcdonalds.McDonaldsCartItem;
import com.example.demo.agent.skill.mcdonalds.McDonaldsCartState;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 麦当劳 MCP 响应解析（地址/门店/算价/下单）。
 */
public final class McDonaldsMcpParsers {

    private static final Pattern ADDRESS_ID = Pattern.compile("\"addressId\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern FULL_ADDRESS = Pattern.compile("\"fullAddress\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MARKDOWN_ADDRESS_ID = Pattern.compile(
            "(?:地址ID|addressId)[\"'：:\\s]*([0-9A-Za-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKDOWN_FULL_ADDRESS = Pattern.compile(
            "(?:^|\\R)\\s*[-*•]?\\s*(?:fullAddress|详细地址|地址)[\"'：:\\s]+([^\\n\\r]+)",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    private static final Pattern MARKDOWN_JSON_BLOCK = Pattern.compile(
            "```(?:json)?\\s*([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);

    private McDonaldsMcpParsers() {
    }

    /**
     * 解析外送地址列表（兼容 JSON 与 markdown 正文）。
     *
     * @param rawJson      MCP rawJson
     * @param displayText  已格式化展示文本
     * @param objectMapper JSON
     * @return 地址选项
     */
    public static List<McDonaldsCartState.AddressOption> parseAddresses(
            String rawJson, String displayText, ObjectMapper objectMapper) {
        List<McDonaldsCartState.AddressOption> list = parseAddresses(rawJson, objectMapper);
        if (!list.isEmpty()) {
            return list;
        }
        String unwrappedDisplay = unwrapTextPayload(displayText, objectMapper);
        list = parseAddressesFromEmbeddedJson(unwrappedDisplay, objectMapper);
        if (!list.isEmpty()) {
            return list;
        }
        list = parseAddressesFromMarkdown(unwrappedDisplay);
        if (!list.isEmpty()) {
            return list;
        }
        String unwrappedRaw = unwrapTextPayload(rawJson, objectMapper);
        if (unwrappedRaw != null && !unwrappedRaw.equals(unwrappedDisplay)) {
            list = parseAddressesFromEmbeddedJson(unwrappedRaw, objectMapper);
            if (!list.isEmpty()) {
                return list;
            }
            return parseAddressesFromMarkdown(unwrappedRaw);
        }
        return List.of();
    }

    /**
     * 解析外送地址列表。
     *
     * @param rawJson      MCP rawJson
     * @param objectMapper JSON
     * @return 地址选项
     */
    public static List<McDonaldsCartState.AddressOption> parseAddresses(String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractData(rawJson, objectMapper);
        if (data == null) {
            return List.of();
        }
        return parseAddressArray(data.path("addresses").isArray() ? data.path("addresses")
                : data.isArray() ? data : null, objectMapper, data);
    }

    private static List<McDonaldsCartState.AddressOption> parseAddressArray(
            JsonNode addresses, ObjectMapper objectMapper, JsonNode dataFallback) {
        JsonNode array = addresses;
        if (array == null || !array.isArray()) {
            if (dataFallback != null && dataFallback.isObject()) {
                array = dataFallback.path("addresses");
            }
        }
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<McDonaldsCartState.AddressOption> list = new ArrayList<>();
        for (JsonNode item : array) {
            addAddressNode(list, item);
        }
        return list;
    }

    private static List<McDonaldsCartState.AddressOption> parseAddressesFromEmbeddedJson(
            String text, ObjectMapper objectMapper) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<McDonaldsCartState.AddressOption> fromBlocks = parseAddressesFromJsonBlocks(text, objectMapper);
        if (!fromBlocks.isEmpty()) {
            return fromBlocks;
        }
        JsonNode embedded = tryParseEmbeddedJson(text, objectMapper);
        if (embedded != null) {
            List<McDonaldsCartState.AddressOption> fromData = parseAddressArray(
                    embedded.path("addresses"), objectMapper, embedded);
            if (!fromData.isEmpty()) {
                return fromData;
            }
        }
        return parseAddressesByRegex(text);
    }

    private static List<McDonaldsCartState.AddressOption> parseAddressesFromJsonBlocks(
            String text, ObjectMapper objectMapper) {
        Matcher matcher = MARKDOWN_JSON_BLOCK.matcher(text);
        while (matcher.find()) {
            List<McDonaldsCartState.AddressOption> list =
                    parseAddressesFromEmbeddedJson(matcher.group(1).trim(), objectMapper);
            if (!list.isEmpty()) {
                return list;
            }
        }
        return List.of();
    }

    private static List<McDonaldsCartState.AddressOption> parseAddressesFromMarkdown(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        Matcher idMatcher = MARKDOWN_ADDRESS_ID.matcher(text);
        while (idMatcher.find()) {
            ids.add(idMatcher.group(1));
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>();
        Matcher addrMatcher = MARKDOWN_FULL_ADDRESS.matcher(text);
        while (addrMatcher.find()) {
            String label = addrMatcher.group(1).trim();
            if (!label.isBlank() && !label.matches("(?i)(storeCode|beCode|addressId).*")) {
                labels.add(label);
            }
        }
        List<McDonaldsCartState.AddressOption> list = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String label = i < labels.size() ? labels.get(i) : "地址 " + (i + 1);
            list.add(new McDonaldsCartState.AddressOption(ids.get(i), label));
        }
        return list;
    }

    private static String unwrapTextPayload(String rawOrText, ObjectMapper objectMapper) {
        if (rawOrText == null || rawOrText.isBlank()) {
            return rawOrText;
        }
        String trimmed = rawOrText.trim();
        if (!trimmed.startsWith("{")) {
            return rawOrText;
        }
        try {
            JsonNode root = objectMapper.readTree(trimmed);
            if (root.has("_text")) {
                return root.path("_text").asText("");
            }
        } catch (Exception ignored) {
            // keep original
        }
        return rawOrText;
    }

    private static List<McDonaldsCartState.AddressOption> parseAddressesByRegex(String text) {
        List<String> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        Matcher idMatcher = ADDRESS_ID.matcher(text);
        while (idMatcher.find()) {
            ids.add(idMatcher.group(1));
        }
        Matcher addrMatcher = FULL_ADDRESS.matcher(text);
        while (addrMatcher.find()) {
            labels.add(addrMatcher.group(1));
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        List<McDonaldsCartState.AddressOption> list = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String label = i < labels.size() ? labels.get(i) : "地址 " + (i + 1);
            list.add(new McDonaldsCartState.AddressOption(ids.get(i), label));
        }
        return list;
    }

    private static void addAddressNode(List<McDonaldsCartState.AddressOption> list, JsonNode item) {
        String id = item.path("addressId").asText("");
        if (id.isBlank()) {
            id = item.path("id").asText("");
        }
        String label = item.path("fullAddress").asText("");
        if (label.isBlank()) {
            label = item.path("address").asText("");
        }
        if (label.isBlank()) {
            String contact = item.path("contactName").asText("");
            String phone = item.path("phone").asText("");
            label = (contact + " " + phone).trim();
        }
        if (!id.isBlank()) {
            list.add(new McDonaldsCartState.AddressOption(id, label.isBlank() ? "地址 " + id : label));
        }
    }

    private static JsonNode tryParseEmbeddedJson(String text, ObjectMapper objectMapper) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(text.substring(start, end + 1));
            if (root.has("data")) {
                return root.get("data");
            }
            return root;
        } catch (Exception e) {
            return null;
        }
    }

    public static List<McDonaldsCartState.StoreOption> parseStores(
            String rawJson, String displayText, ObjectMapper objectMapper) {
        List<McDonaldsCartState.StoreOption> list = parseStores(rawJson, objectMapper);
        if (!list.isEmpty()) {
            return list;
        }
        list = parseStoresFromEmbeddedJson(displayText, objectMapper);
        if (!list.isEmpty()) {
            return list;
        }
        return parseStoresFromEmbeddedJson(rawJson, objectMapper);
    }

    /**
     * 解析门店列表。
     *
     * @param rawJson      MCP rawJson
     * @param objectMapper JSON
     * @return 门店选项
     */
    public static List<McDonaldsCartState.StoreOption> parseStores(String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractData(rawJson, objectMapper);
        if (data == null) {
            return List.of();
        }
        JsonNode stores = data.isArray() ? data : data.path("stores");
        if (!stores.isArray()) {
            return List.of();
        }
        List<McDonaldsCartState.StoreOption> list = new ArrayList<>();
        for (JsonNode item : stores) {
            String storeCode = item.path("storeCode").asText("");
            if (!storeCode.isBlank()) {
                list.add(new McDonaldsCartState.StoreOption(
                        storeCode,
                        item.path("beCode").asText(""),
                        item.path("storeName").asText("麦当劳门店")));
            }
        }
        return list;
    }

    private static List<McDonaldsCartState.StoreOption> parseStoresFromEmbeddedJson(
            String text, ObjectMapper objectMapper) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        JsonNode embedded = tryParseEmbeddedJson(text, objectMapper);
        if (embedded == null) {
            return parseStoresByRegex(text);
        }
        if (embedded.isArray()) {
            return parseStoreArray(embedded);
        }
        return parseStoreArray(embedded.path("stores").isArray() ? embedded.path("stores") : embedded);
    }

    private static List<McDonaldsCartState.StoreOption> parseStoreArray(JsonNode stores) {
        if (stores == null || !stores.isArray()) {
            return List.of();
        }
        List<McDonaldsCartState.StoreOption> list = new ArrayList<>();
        for (JsonNode item : stores) {
            String storeCode = item.path("storeCode").asText("");
            if (!storeCode.isBlank()) {
                list.add(new McDonaldsCartState.StoreOption(
                        storeCode,
                        item.path("beCode").asText(""),
                        item.path("storeName").asText("麦当劳门店")));
            }
        }
        return list;
    }

    private static List<McDonaldsCartState.StoreOption> parseStoresByRegex(String text) {
        Pattern storeCode = Pattern.compile("\"storeCode\"\\s*:\\s*\"([^\"]+)\"");
        Pattern beCode = Pattern.compile("\"beCode\"\\s*:\\s*\"([^\"]+)\"");
        Pattern storeName = Pattern.compile("\"storeName\"\\s*:\\s*\"([^\"]+)\"");
        List<String> codes = new ArrayList<>();
        List<String> bes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Matcher m1 = storeCode.matcher(text);
        while (m1.find()) {
            codes.add(m1.group(1));
        }
        Matcher m2 = beCode.matcher(text);
        while (m2.find()) {
            bes.add(m2.group(1));
        }
        Matcher m3 = storeName.matcher(text);
        while (m3.find()) {
            names.add(m3.group(1));
        }
        if (codes.isEmpty()) {
            return List.of();
        }
        List<McDonaldsCartState.StoreOption> list = new ArrayList<>();
        for (int i = 0; i < codes.size(); i++) {
            list.add(new McDonaldsCartState.StoreOption(
                    codes.get(i),
                    i < bes.size() ? bes.get(i) : "",
                    i < names.size() ? names.get(i) : "麦当劳门店"));
        }
        return list;
    }

    /**
     * 格式化算价结果为可读摘要，并提取 takeWayCode。
     *
     * @param rawJson      MCP rawJson
     * @param objectMapper JSON
     * @return 摘要与 takeWayCode
     */
    public static PriceSummary parsePriceSummary(String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractData(rawJson, objectMapper);
        if (data == null) {
            return new PriceSummary("（算价结果为空）", "");
        }
        String takeWayCode = "";
        JsonNode takeWayList = data.path("takeWayList");
        if (takeWayList.isArray() && !takeWayList.isEmpty()) {
            takeWayCode = takeWayList.get(0).path("code").asText(
                    takeWayList.get(0).path("takeWayCode").asText(""));
        }
        double productPrice = data.path("productPrice").asDouble(data.path("price").asDouble(0)) / 100.0;
        double deliveryPrice = data.path("deliveryPrice").asDouble(0) / 100.0;
        double total = data.path("price").asDouble(0) / 100.0;
        if (total == 0 && productPrice > 0) {
            total = productPrice + deliveryPrice;
        }
        StringBuilder sb = new StringBuilder("订单明细：\n");
        JsonNode productList = data.path("productList");
        if (productList.isArray()) {
            for (JsonNode p : productList) {
                sb.append("· ").append(p.path("productName").asText("商品"))
                        .append(" x").append(p.path("quantity").asInt(1));
                double sub = p.path("subtotal").asDouble(0) / 100.0;
                if (sub > 0) {
                    sb.append(" ￥").append(String.format("%.2f", sub));
                }
                sb.append('\n');
            }
        }
        if (deliveryPrice > 0) {
            sb.append("配送费：￥").append(String.format("%.2f", deliveryPrice)).append('\n');
        }
        if (total > 0) {
            sb.append("应付合计：￥").append(String.format("%.2f", total));
        }
        return new PriceSummary(sb.toString().trim(), takeWayCode);
    }

    /**
     * 解析创建订单结果。
     *
     * @param rawJson      MCP rawJson
     * @param objectMapper JSON
     * @return 订单号与支付链接
     */
    public static Optional<CreatedOrder> parseCreatedOrder(String rawJson, ObjectMapper objectMapper) {
        JsonNode data = extractData(rawJson, objectMapper);
        if (data == null) {
            return Optional.empty();
        }
        String orderId = data.path("orderId").asText("");
        String payUrl = data.path("payH5Url").asText("");
        if (orderId.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new CreatedOrder(orderId, payUrl));
    }

    /**
     * 构建算价/下单 items 数组。
     *
     * @param objectMapper JSON
     * @param items        购物车
     * @return items 节点
     */
    public static ArrayNode buildItemsNode(ObjectMapper objectMapper, List<McDonaldsCartItem> items) {
        ArrayNode array = objectMapper.createArrayNode();
        for (McDonaldsCartItem item : items) {
            ObjectNode node = array.addObject();
            node.put("productCode", item.productCode());
            node.put("quantity", item.quantity());
        }
        return array;
    }

    /**
     * 算价摘要。
     *
     * @param text        可读文本
     * @param takeWayCode 取餐方式
     */
    public record PriceSummary(String text, String takeWayCode) {
    }

    /**
     * 创建订单结果。
     *
     * @param orderId  订单号
     * @param payH5Url 支付链接
     */
    public record CreatedOrder(String orderId, String payH5Url) {
    }

    private static JsonNode extractData(String rawJson, ObjectMapper objectMapper) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root.has("_structured")) {
                JsonNode structured = root.get("_structured");
                if (structured.has("data")) {
                    JsonNode data = structured.get("data");
                    if (!data.isMissingNode() && !data.isNull()) {
                        return data.isTextual() ? objectMapper.readTree(data.asText("")) : data;
                    }
                }
            }
            if (root.has("data")) {
                JsonNode data = root.get("data");
                return data.isMissingNode() || data.isNull() ? null
                        : data.isTextual() ? objectMapper.readTree(data.asText("")) : data;
            }
            if (root.has("_text")) {
                String text = root.path("_text").asText("");
                JsonNode fromText = tryParseEmbeddedJson(text, objectMapper);
                if (fromText != null) {
                    return fromText;
                }
                try {
                    JsonNode parsed = objectMapper.readTree(text);
                    if (parsed.has("data")) {
                        JsonNode data = parsed.get("data");
                        return data.isMissingNode() || data.isNull() ? null : data;
                    }
                } catch (Exception ignored) {
                    return null;
                }
            }
            return root;
        } catch (Exception e) {
            return null;
        }
    }
}
