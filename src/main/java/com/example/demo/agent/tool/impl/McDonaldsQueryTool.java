package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import com.example.demo.service.mcdonalds.McDonaldsQueryService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 麦当劳只读查询 Tool（Chat LLM 可见）。
 *
 * <p>写操作请走 {@link com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor}。</p>
 */
@Component
public class McDonaldsQueryTool implements Tool {

    private static final Set<String> WRITE_ACTIONS = Set.of(
            "create_order", "bind_coupons", "points_redeem", "create_address", "calculate_price");

    private final McDonaldsQueryService queryService;
    private final McDonaldsUserBindingStore bindingStore;
    private final ObjectMapper objectMapper;

    /**
     * @param queryService  只读查询服务
     * @param bindingStore  用户绑定
     * @param objectMapper  JSON
     */
    public McDonaldsQueryTool(McDonaldsQueryService queryService,
                              McDonaldsUserBindingStore bindingStore,
                              ObjectMapper objectMapper) {
        this.queryService = queryService;
        this.bindingStore = bindingStore;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "mcdonalds_query";
    }

    @Override
    public String description() {
        return "麦当劳只读查询：附近门店、菜单、餐品详情、营养、活动日历、可领券/我的券、积分账户、"
                + "积分兑换列表与详情、订单查询、门店可用券。"
                + "查菜单(meals)时若无 store_code，请传 city 或 address，系统会自动查附近门店再拉菜单。"
                + "nearby_stores 需 city+address(keyword)。"
                + "问价/点餐请用 skill_invoke(skill=mcdonalds, action=order)。"
                + "绑定账号请用 skill_invoke(skill=mcdonalds, action=bind)。"
                + "下单/领券/积分兑换/create_order 禁止调用本工具。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        "nearby_stores", "meals", "meal_detail", "nutrition", "campaign_calendar",
                        "available_coupons", "my_coupons", "my_points", "points_products",
                        "points_product_detail", "query_order", "store_coupons"),
                "description", "只读 action"));
        properties.put("store_code", Map.of("type", "string", "description", "门店编码"));
        properties.put("product_code", Map.of("type", "string", "description", "餐品/商品编码"));
        properties.put("order_id", Map.of("type", "string", "description", "订单号"));
        properties.put("address", Map.of("type", "string", "description", "地址/位置关键词"));
        properties.put("city", Map.of("type", "string", "description", "城市"));
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", List.of("action"));
    }

    @Override
    public String execute(String input) {
        return "错误：mcdonalds_query 需要用户上下文";
    }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数";
        }
        if (WRITE_ACTIONS.contains(action)) {
            return "错误：「" + action + "」为写操作，请直接说「帮我点麦当劳」或「帮我领麦当劳券」。";
        }
        if (userId == null || !bindingStore.isBound(userId)) {
            return "错误：请先绑定麦当劳账号。请使用 skill_invoke(skill=mcdonalds, action=bind) 或回复「绑定麦当劳」。";
        }
        ObjectNode args = buildArgs(input);
        McDonaldsOutcome outcome = queryService.query(userId, action, args);
        if (!outcome.success()) {
            return "错误：" + outcome.errorMessage();
        }
        return outcome.text();
    }

    private ObjectNode buildArgs(String input) {
        ObjectNode node = objectMapper.createObjectNode();
        putIfPresent(node, "storeCode", ToolJson.field(input, "store_code"));
        putIfPresent(node, "productCode", ToolJson.field(input, "product_code"));
        putIfPresent(node, "orderId", ToolJson.field(input, "order_id"));
        putIfPresent(node, "address", ToolJson.field(input, "address"));
        putIfPresent(node, "city", ToolJson.field(input, "city"));
        String address = ToolJson.field(input, "address");
        if (address != null && !address.isBlank()) {
            node.put("keyword", address.trim());
        }
        return node;
    }

    private static void putIfPresent(ObjectNode node, String key, String value) {
        if (value != null && !value.isBlank()) {
            node.put(key, value.trim());
        }
    }
}
