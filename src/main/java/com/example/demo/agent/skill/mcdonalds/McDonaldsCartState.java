package com.example.demo.agent.skill.mcdonalds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 点餐流程购物车与会话上下文（序列化进 {@link McDonaldsSession#cartJson()}）。
 */
public final class McDonaldsCartState {

    private final List<McDonaldsCartItem> items;
    private final List<McDonaldsMealOption> pendingCandidates;
    private final List<AddressOption> addresses;
    private final List<StoreOption> stores;
    private final String seedQuery;
    private final String takeWayCode;
    private final String menuRawJson;
    private final boolean addressListLoaded;

    /**
     * @param items              已选商品
     * @param pendingCandidates  待选 Top3
     * @param addresses          外送地址列表缓存
     * @param stores             门店列表缓存
     * @param seedQuery          入口消息中的商品关键词
     * @param takeWayCode        到店取餐方式（算价后写入）
     * @param menuRawJson        当前门店菜单原始 JSON
     * @param addressListLoaded  是否已拉取过地址列表
     */
    public McDonaldsCartState(
            List<McDonaldsCartItem> items,
            List<McDonaldsMealOption> pendingCandidates,
            List<AddressOption> addresses,
            List<StoreOption> stores,
            String seedQuery,
            String takeWayCode,
            String menuRawJson,
            boolean addressListLoaded) {
        this.items = items == null ? List.of() : List.copyOf(items);
        this.pendingCandidates = pendingCandidates == null ? List.of() : List.copyOf(pendingCandidates);
        this.addresses = addresses == null ? List.of() : List.copyOf(addresses);
        this.stores = stores == null ? List.of() : List.copyOf(stores);
        this.seedQuery = seedQuery == null ? "" : seedQuery;
        this.takeWayCode = takeWayCode == null ? "" : takeWayCode;
        this.menuRawJson = menuRawJson == null ? "" : menuRawJson;
        this.addressListLoaded = addressListLoaded;
    }

    /**
     * 外送地址选项。
     *
     * @param addressId   地址 ID
     * @param fullAddress 展示文案
     */
    public record AddressOption(String addressId, String fullAddress) {
    }

    /**
     * 门店选项。
     *
     * @param storeCode 门店编码
     * @param beCode    BE 编码
     * @param storeName 门店名
     */
    public record StoreOption(String storeCode, String beCode, String storeName) {
    }

    /**
     * 从会话 cartJson 解析；空串时返回空状态。
     *
     * @param cartJson     JSON 字符串
     * @param objectMapper JSON
     * @return 购物车状态
     */
    public static McDonaldsCartState fromJson(String cartJson, ObjectMapper objectMapper) {
        if (cartJson == null || cartJson.isBlank() || "[]".equals(cartJson.trim())) {
            return empty();
        }
        try {
            JsonNode root = objectMapper.readTree(cartJson);
            List<McDonaldsCartItem> items = parseItems(root.path("items"));
            List<McDonaldsMealOption> pending = parseCandidates(root.path("pendingCandidates"));
            List<AddressOption> addresses = parseAddresses(root.path("addresses"));
            List<StoreOption> stores = parseStores(root.path("stores"));
            return new McDonaldsCartState(
                    items,
                    pending,
                    addresses,
                    stores,
                    root.path("seedQuery").asText(""),
                    root.path("takeWayCode").asText(""),
                    root.path("menuRawJson").asText(""),
                    root.path("addressListLoaded").asBoolean(false));
        } catch (Exception e) {
            return empty();
        }
    }

    /**
     * @return 空购物车状态
     */
    public static McDonaldsCartState empty() {
        return new McDonaldsCartState(List.of(), List.of(), List.of(), List.of(), "", "", "", false);
    }

    /**
     * 序列化为 JSON 字符串写入会话。
     *
     * @param objectMapper JSON
     * @return JSON 字符串
     */
    public String toJson(ObjectMapper objectMapper) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode itemsNode = root.putArray("items");
        for (McDonaldsCartItem item : items) {
            ObjectNode node = itemsNode.addObject();
            node.put("productCode", item.productCode());
            node.put("productName", item.productName());
            node.put("quantity", item.quantity());
        }
        if (!pendingCandidates.isEmpty()) {
            ArrayNode pending = root.putArray("pendingCandidates");
            for (McDonaldsMealOption option : pendingCandidates) {
                ObjectNode node = pending.addObject();
                node.put("code", option.code());
                node.put("name", option.name());
                node.put("price", option.price());
            }
        }
        if (!addresses.isEmpty()) {
            ArrayNode arr = root.putArray("addresses");
            for (AddressOption option : addresses) {
                ObjectNode node = arr.addObject();
                node.put("addressId", option.addressId());
                node.put("fullAddress", option.fullAddress());
            }
        }
        if (!stores.isEmpty()) {
            ArrayNode arr = root.putArray("stores");
            for (StoreOption option : stores) {
                ObjectNode node = arr.addObject();
                node.put("storeCode", option.storeCode());
                node.put("beCode", option.beCode());
                node.put("storeName", option.storeName());
            }
        }
        if (!seedQuery.isBlank()) {
            root.put("seedQuery", seedQuery);
        }
        if (!takeWayCode.isBlank()) {
            root.put("takeWayCode", takeWayCode);
        }
        if (!menuRawJson.isBlank()) {
            root.put("menuRawJson", menuRawJson);
        }
        if (addressListLoaded) {
            root.put("addressListLoaded", true);
        }
        return root.toString();
    }

    public List<McDonaldsCartItem> items() {
        return items;
    }

    public List<McDonaldsMealOption> pendingCandidates() {
        return pendingCandidates;
    }

    public List<AddressOption> addresses() {
        return addresses;
    }

    public List<StoreOption> stores() {
        return stores;
    }

    public String seedQuery() {
        return seedQuery;
    }

    public String takeWayCode() {
        return takeWayCode;
    }

    public String menuRawJson() {
        return menuRawJson;
    }

    /**
     * @return 是否已尝试加载地址列表
     */
    public boolean addressListLoaded() {
        return addressListLoaded;
    }

    /**
     * @param query 入口商品关键词
     * @return 新状态
     */
    public McDonaldsCartState withSeedQuery(String query) {
        return new McDonaldsCartState(items, pendingCandidates, addresses, stores, query, takeWayCode, menuRawJson,
                addressListLoaded);
    }

    /**
     * @param candidates Top3 候选
     * @return 新状态
     */
    public McDonaldsCartState withPendingCandidates(List<McDonaldsMealOption> candidates) {
        return new McDonaldsCartState(items, candidates, addresses, stores, seedQuery, takeWayCode, menuRawJson,
                addressListLoaded);
    }

    /**
     * @param cartItems 购物车
     * @return 新状态
     */
    public McDonaldsCartState withItems(List<McDonaldsCartItem> cartItems) {
        return new McDonaldsCartState(cartItems, List.of(), addresses, stores, seedQuery, takeWayCode, menuRawJson,
                addressListLoaded);
    }

    /**
     * @param addressList 地址列表
     * @return 新状态
     */
    public McDonaldsCartState withAddresses(List<AddressOption> addressList) {
        return new McDonaldsCartState(items, pendingCandidates, addressList, stores, seedQuery, takeWayCode,
                menuRawJson, addressListLoaded);
    }

    /**
     * @param storeList 门店列表
     * @return 新状态
     */
    public McDonaldsCartState withStores(List<StoreOption> storeList) {
        return new McDonaldsCartState(items, pendingCandidates, addresses, storeList, seedQuery, takeWayCode,
                menuRawJson, addressListLoaded);
    }

    /**
     * @param menuJson 菜单 JSON
     * @return 新状态
     */
    public McDonaldsCartState withMenuRawJson(String menuJson) {
        return new McDonaldsCartState(items, pendingCandidates, addresses, stores, seedQuery, takeWayCode, menuJson,
                addressListLoaded);
    }

    /**
     * @param code 取餐方式编码
     * @return 新状态
     */
    public McDonaldsCartState withTakeWayCode(String code) {
        return new McDonaldsCartState(items, pendingCandidates, addresses, stores, seedQuery, code, menuRawJson,
                addressListLoaded);
    }

    /**
     * @param loaded 是否已加载地址
     * @return 新状态
     */
    public McDonaldsCartState withAddressListLoaded(boolean loaded) {
        return new McDonaldsCartState(items, pendingCandidates, addresses, stores, seedQuery, takeWayCode, menuRawJson,
                loaded);
    }

    /**
     * 清空 seed 与 pending。
     *
     * @return 新状态
     */
    public McDonaldsCartState clearPending() {
        return new McDonaldsCartState(items, List.of(), addresses, stores, "", takeWayCode, menuRawJson,
                addressListLoaded);
    }

    /**
     * 解析用户输入的序号（1-based）。
     *
     * @param message 用户消息
     * @param max     最大序号
     * @return 序号；无法解析时 -1
     */
    public static int parseChoiceIndex(String message, int max) {
        if (message == null || max <= 0) {
            return -1;
        }
        String t = message.trim();
        if (t.matches("^[1-9]\\d*$")) {
            int idx = Integer.parseInt(t);
            return idx >= 1 && idx <= max ? idx : -1;
        }
        if (t.startsWith("选") && t.length() > 1 && Character.isDigit(t.charAt(1))) {
            int idx = Character.digit(t.charAt(1), 10);
            return idx >= 1 && idx <= max ? idx : -1;
        }
        return -1;
    }

    /**
     * 是否表示选品完成。
     *
     * @param message 用户消息
     * @return true 表示可以算价
     */
    public static boolean isDoneSelecting(String message) {
        if (message == null) {
            return false;
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        return m.contains("就这些") || m.contains("好了") || m.contains("可以了")
                || m.contains("确认商品") || m.equals("下单") || m.contains("去结算");
    }

    private static List<McDonaldsCartItem> parseItems(JsonNode node) {
        List<McDonaldsCartItem> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            list.add(new McDonaldsCartItem(
                    item.path("productCode").asText(""),
                    item.path("productName").asText(""),
                    Math.max(1, item.path("quantity").asInt(1))));
        }
        return list;
    }

    private static List<McDonaldsMealOption> parseCandidates(JsonNode node) {
        List<McDonaldsMealOption> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            list.add(new McDonaldsMealOption(
                    item.path("code").asText(""),
                    item.path("name").asText(""),
                    item.path("price").asText("")));
        }
        return list;
    }

    private static List<AddressOption> parseAddresses(JsonNode node) {
        List<AddressOption> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            list.add(new AddressOption(
                    item.path("addressId").asText(""),
                    item.path("fullAddress").asText("")));
        }
        return list;
    }

    private static List<StoreOption> parseStores(JsonNode node) {
        List<StoreOption> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            list.add(new StoreOption(
                    item.path("storeCode").asText(""),
                    item.path("beCode").asText(""),
                    item.path("storeName").asText("")));
        }
        return list;
    }
}
