package com.example.demo.agent.routing;

import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;

/**
 * 统一 LLM 路由决策。
 *
 * @param route               目标链路
 * @param clearTravelPending  是否清除旅游 Skill 待确认/待补槽
 * @param clearDidiSession    是否清除滴滴 Skill 会话与估价暂存
 * @param clearMcdSession     是否清除麦当劳 Skill 会话（换话题时）
 * @param didiIntent          滴滴子意图（route=DIDI 时）
 * @param mcdIntent           麦当劳子意图（route=MCDONALDS 时）
 * @param origin              估价出发地
 * @param destination         估价目的地
 * @param city                城市
 * @param orderId             订单号
 */
public record RouteDecision(
        AgentRoute route,
        boolean clearTravelPending,
        boolean clearDidiSession,
        boolean clearMcdSession,
        DidiIntent.Type didiIntent,
        McDonaldsIntent.Type mcdIntent,
        String origin,
        String destination,
        String city,
        String orderId) {

    /**
     * 默认走 Chat，不清状态。
     *
     * @return Chat 路由
     */
    public static RouteDecision chat() {
        return new RouteDecision(AgentRoute.CHAT, false, false, false, null, null, "", "", "", "");
    }

    /**
     * 走 Chat 并清除麦当劳进行中会话（用户换话题）。
     *
     * @return Chat 路由
     */
    public static RouteDecision chatClearMcd() {
        return new RouteDecision(AgentRoute.CHAT, false, false, true, null, null, "", "", "", "");
    }

    /**
     * 进入滴滴 Skill（新意图）。
     *
     * @param intent 滴滴子意图
     * @return 路由决策
     */
    public static RouteDecision didi(DidiIntent.Type intent) {
        return new RouteDecision(AgentRoute.DIDI, false, false, false, intent, null, "", "", "", "");
    }

    /**
     * 继续滴滴多轮（选车型 / 取消确认等）。
     *
     * @return 路由决策
     */
    public static RouteDecision continueDidi() {
        return new RouteDecision(AgentRoute.CONTINUE_DIDI, false, false, false, null, null, "", "", "", "");
    }

    /**
     * 进入麦当劳 Skill（新意图）。
     *
     * @param intent 麦当劳子意图
     * @return 路由决策
     */
    public static RouteDecision mcdonalds(McDonaldsIntent.Type intent) {
        return new RouteDecision(AgentRoute.MCDONALDS, false, false, false, null, intent, "", "", "", "");
    }

    /**
     * 继续麦当劳多轮。
     *
     * @return 路由决策
     */
    public static RouteDecision continueMcdonalds() {
        return new RouteDecision(AgentRoute.CONTINUE_MCDONALDS, false, false, false, null, null, "", "", "", "");
    }

    /**
     * 进入旅游 Skill（多步行程规划）。
     *
     * @return 路由决策
     */
    public static RouteDecision travel() {
        return new RouteDecision(AgentRoute.TRAVEL, false, false, false, null, null, "", "", "", "");
    }

    /**
     * 是否进入任一 Skill 链路（含继续多轮）。
     *
     * @return 非 CHAT 时 true
     */
    public boolean isSkillRoute() {
        return route != AgentRoute.CHAT;
    }
}
