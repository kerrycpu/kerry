package com.example.demo.service.mcdonalds;

import com.example.demo.agent.skill.mcdonalds.McDonaldsCartItem;
import com.example.demo.agent.skill.mcdonalds.McDonaldsCartState;
import com.example.demo.agent.skill.mcdonalds.McDonaldsMealOption;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.service.mcdonalds.impl.McDonaldsApiClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * 麦当劳写操作 MCP 门面（Skill 内部调用）。
 */
@Service
public class McDonaldsOrderService {

    private final McDonaldsApiClient apiClient;
    private final ObjectMapper objectMapper;

    /**
     * @param apiClient    MCP 客户端
     * @param objectMapper JSON
     */
    public McDonaldsOrderService(McDonaldsApiClient apiClient, ObjectMapper objectMapper) {
        this.apiClient = apiClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 调用写操作 MCP Tool。
     *
     * @param userId   用户 ID
     * @param toolName MCP 工具名
     * @param args     参数
     * @return 结果
     */
    public McDonaldsOutcome call(String userId, String toolName, ObjectNode args) {
        return apiClient.callTool(userId, toolName, args);
    }

    /**
     * 查询附近门店（到店自取）。
     *
     * @param userId  用户 ID
     * @param city    城市
     * @param keyword 位置关键词
     * @return MCP 结果
     */
    public McDonaldsOutcome queryNearbyStores(String userId, String city, String keyword) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("searchType", 2);
        args.put("beType", 1);
        args.put("city", city == null || city.isBlank() ? "杭州" : city.trim());
        args.put("keyword", keyword == null || keyword.isBlank() ? args.get("city").asText() : keyword.trim());
        return apiClient.callTool(userId, "query-nearby-stores", args);
    }

    /**
     * 外送：按地址查可配送门店。
     *
     * @param userId    用户 ID
     * @param addressId 地址 ID
     * @return MCP 结果
     */
    public McDonaldsOutcome queryDeliveryStores(String userId, String addressId) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("addressId", addressId);
        args.put("beType", 2);
        return apiClient.callTool(userId, "delivery-query-stores", args);
    }

    /**
     * 新建外送配送地址。
     *
     * @param userId  用户 ID
     * @param address 地址字段
     * @return MCP 结果
     */
    public McDonaldsOutcome createDeliveryAddress(String userId, DeliveryAddressRequest address) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("city", address.city());
        args.put("contactName", address.contactName());
        args.put("phone", address.phone());
        args.put("address", address.address());
        args.put("addressDetail", address.addressDetail());
        return apiClient.callTool(userId, "delivery-create-address", args);
    }

    /**
     * 查询门店菜单。
     *
     * @param userId    用户 ID
     * @param session   当前会话（含门店与就餐方式）
     * @return MCP 结果
     */
    public McDonaldsOutcome queryMeals(String userId, McDonaldsSession session) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("storeCode", session.storeCode());
        if (session.beCode() != null && !session.beCode().isBlank()) {
            args.put("beCode", session.beCode());
        }
        int beType = session.beType() == null ? 1 : session.beType();
        args.put("beType", beType);
        args.put("orderType", beType == 2 ? 2 : 1);
        return apiClient.callTool(userId, "query-meals", args);
    }

    /**
     * 算价。
     *
     * @param userId  用户 ID
     * @param session 会话
     * @param items   购物车
     * @return MCP 结果
     */
    public McDonaldsOutcome calculatePrice(String userId, McDonaldsSession session, List<McDonaldsCartItem> items) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("storeCode", session.storeCode());
        if (session.beCode() != null && !session.beCode().isBlank()) {
            args.put("beCode", session.beCode());
        }
        int beType = session.beType() == null ? 1 : session.beType();
        args.put("beType", beType);
        args.put("orderType", beType == 2 ? 2 : 1);
        args.set("items", McDonaldsMcpParsers.buildItemsNode(objectMapper, items));
        return apiClient.callTool(userId, "calculate-price", args);
    }

    /**
     * 创建订单。
     *
     * @param userId      用户 ID
     * @param session     会话
     * @param items       购物车
     * @param takeWayCode 到店取餐方式（外送可为空）
     * @return MCP 结果
     */
    public McDonaldsOutcome createOrder(String userId, McDonaldsSession session,
                                        List<McDonaldsCartItem> items, String takeWayCode) {
        ObjectNode args = objectMapper.createObjectNode();
        args.put("storeCode", session.storeCode());
        args.put("beCode", session.beCode());
        int beType = session.beType() == null ? 1 : session.beType();
        args.put("beType", beType);
        args.put("orderType", beType == 2 ? 2 : 1);
        if (beType == 2 && session.addressId() != null && !session.addressId().isBlank()) {
            args.put("addressId", session.addressId());
        }
        if (takeWayCode != null && !takeWayCode.isBlank()) {
            args.put("takeWayCode", takeWayCode);
        }
        args.set("items", McDonaldsMcpParsers.buildItemsNode(objectMapper, items));
        return apiClient.callTool(userId, "create-order", args);
    }
}
