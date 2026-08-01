package com.example.demo.service.mcdonalds;

import com.example.demo.service.mcdonalds.impl.McDonaldsApiClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * 麦当劳只读 MCP 查询门面。
 *
 * <p>对菜单/附近门店等 action 自动补全 MCP 必填参数，并在缺门店时串联 nearby → meals。</p>
 */
@Service
public class McDonaldsQueryService {

    private final McDonaldsApiClient apiClient;
    private final ObjectMapper objectMapper;

    /**
     * @param apiClient    MCP 客户端
     * @param objectMapper JSON
     */
    public McDonaldsQueryService(McDonaldsApiClient apiClient, ObjectMapper objectMapper) {
        this.apiClient = apiClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 按 action 与参数节点查询。
     *
     * @param userId    用户 ID
     * @param action    action
     * @param arguments 参数
     * @return 结果
     */
    public McDonaldsOutcome query(String userId, String action, ObjectNode arguments) {
        String toolName = mapActionToTool(action);
        if (toolName == null) {
            return McDonaldsOutcome.fail("未知只读 action: " + action);
        }
        ObjectNode args = arguments == null ? objectMapper.createObjectNode() : arguments.deepCopy();
        enrichArguments(action, args);

        if ("meals".equals(action)) {
            return queryMeals(userId, args);
        }
        return apiClient.callTool(userId, toolName, args);
    }

    private McDonaldsOutcome queryMeals(String userId, ObjectNode args) {
        if (!args.has("storeCode") || args.path("storeCode").asText("").isBlank()) {
            McDonaldsOutcome resolved = resolveNearbyStore(userId, args);
            if (!resolved.success()) {
                return resolved;
            }
            Optional<McDonaldsStoreRef> store = McDonaldsResponseParser.firstStore(resolved.rawJson(), objectMapper);
            if (store.isEmpty()) {
                return McDonaldsOutcome.fail("未找到附近麦当劳门店，请发送具体地址，例如「杭州西湖附近麦当劳菜单」。");
            }
            args.put("storeCode", store.get().storeCode());
            if (store.get().beCode() != null && !store.get().beCode().isBlank()) {
                args.put("beCode", store.get().beCode());
            }
        }
        if (!args.has("orderType")) {
            args.put("orderType", 1);
        }
        if (!args.has("beType")) {
            args.put("beType", 1);
        }

        McDonaldsOutcome outcome = apiClient.callTool(userId, "query-meals", args);
        if (!outcome.success()) {
            return outcome;
        }
        String formatted = McDonaldsMenuFormatter.format(outcome.text(), outcome.rawJson(), objectMapper);
        return McDonaldsOutcome.ok(formatted, outcome.rawJson());
    }

    private McDonaldsOutcome resolveNearbyStore(String userId, ObjectNode sourceArgs) {
        ObjectNode nearbyArgs = objectMapper.createObjectNode();
        copyIfPresent(sourceArgs, nearbyArgs, "city");
        copyIfPresent(sourceArgs, nearbyArgs, "keyword");
        copyIfPresent(sourceArgs, nearbyArgs, "address");
        enrichNearbyArgs(nearbyArgs);
        return apiClient.callTool(userId, "query-nearby-stores", nearbyArgs);
    }

    private void enrichArguments(String action, ObjectNode args) {
        if ("campaign_calendar".equals(action) && !args.has("specifiedDate")) {
            args.put("specifiedDate", LocalDate.now(ZoneId.of("Asia/Shanghai")).toString());
        }
        if ("nearby_stores".equals(action)) {
            enrichNearbyArgs(args);
        }
    }

    private void enrichNearbyArgs(ObjectNode args) {
        if (!args.has("searchType")) {
            args.put("searchType", 2);
        }
        if (!args.has("beType")) {
            args.put("beType", 1);
        }
        if (!args.has("keyword")) {
            if (args.has("address") && !args.path("address").asText("").isBlank()) {
                args.put("keyword", args.path("address").asText("").trim());
            } else if (args.has("city") && !args.path("city").asText("").isBlank()) {
                args.put("keyword", args.path("city").asText("").trim());
            } else {
                args.put("keyword", "市中心");
            }
        }
        if (!args.has("city") || args.path("city").asText("").isBlank()) {
            args.put("city", args.path("keyword").asText("市中心"));
        }
    }

    private static void copyIfPresent(ObjectNode from, ObjectNode to, String field) {
        if (from.has(field) && !from.path(field).asText("").isBlank()) {
            to.put(field, from.path(field).asText("").trim());
        }
    }

    private static String mapActionToTool(String action) {
        if (action == null) {
            return null;
        }
        return switch (action) {
            case "nearby_stores" -> "query-nearby-stores";
            case "meals" -> "query-meals";
            case "meal_detail" -> "query-meal-detail";
            case "nutrition" -> "list-nutrition-foods";
            case "campaign_calendar" -> "campaign-calendar";
            case "available_coupons" -> "available-coupons";
            case "my_coupons" -> "query-my-coupons";
            case "my_points" -> "query-my-account";
            case "points_products" -> "mall-points-products";
            case "points_product_detail" -> "mall-product-detail";
            case "query_order" -> "query-order";
            case "store_coupons" -> "query-store-coupons";
            default -> null;
        };
    }
}
