package com.example.demo.agent.routing;

/**
 * Agent 统一路由目标。
 */
public enum AgentRoute {

    /** 普通对话（ChatHandler + Function Calling） */
    CHAT,

    /** 滴滴 Skill（新意图） */
    DIDI,

    /** 继续滴滴多轮（选车型 / 取消确认） */
    CONTINUE_DIDI,

    /** 出行旅游 Skill（新规划） */
    TRAVEL,

    /** 继续旅游 Skill 多轮（补槽 / 确认） */
    CONTINUE_TRAVEL,

    /** 麦当劳 Skill（新意图） */
    MCDONALDS,

    /** 继续麦当劳多轮（绑定 / 点餐 / 支付） */
    CONTINUE_MCDONALDS,

    /** 非遗文化探索（新开） */
    CULTURE,

    /** 继续非遗文化多轮（追问主题 / 识图讲解后追问） */
    CONTINUE_CULTURE
}
