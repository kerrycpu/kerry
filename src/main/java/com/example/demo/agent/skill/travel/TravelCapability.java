package com.example.demo.agent.skill.travel;

/**
 * Travel 领域能力（可被 Agent 单点或组合调用，无强制步骤链）。
 */
public enum TravelCapability {
    /** 查火车票余票 */
    TICKET,
    /** 查天气 */
    WEATHER,
    /** 搜攻略 */
    GUIDE,
    /** 搜景点 */
    POI,
    /** 搜酒店 */
    HOTEL,
    /** 搜美食 */
    FOOD,
    /** 路线规划 */
    ROUTE
}
