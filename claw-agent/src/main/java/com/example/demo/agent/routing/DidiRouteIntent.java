package com.example.demo.agent.routing;

/**
 * 滴滴路由子意图（Agent 内核枚举；与域内 {@code DidiIntent.Type} 值同名以便互转）。
 */
public enum DidiRouteIntent {
    /** 估价 */
    ESTIMATE,
    /** 选择车型下单 */
    SELECT_CAR,
    /** 列出 session 全部订单 */
    LIST_ORDERS,
    /** 查询指定订单 */
    QUERY,
    /** 取消订单（需二次确认） */
    CANCEL
}
