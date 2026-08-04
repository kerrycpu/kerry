package com.example.demo.agent.routing;

/**
 * 麦当劳路由子意图（Agent 内核枚举；与域内 {@code McDonaldsIntent.Type} 值同名以便互转）。
 */
public enum McDonaldsRouteIntent {
    /** 点餐 */
    ORDER,
    /** 领券 */
    BIND_COUPONS,
    /** 积分兑换 */
    POINTS_REDEEM,
    /** 绑定账号 */
    BIND_ACCOUNT,
    /** 查单/取消订单 */
    QUERY_ORDER
}
