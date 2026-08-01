package com.example.demo.agent.routing;

/**
 * 统一路由上下文快照（各 Skill 贡献者填充）。
 *
 * @param userId                 当前用户 ID
 * @param didiSessionState       滴滴会话状态名
 * @param travelPending          旅游 Skill 是否有 pending
 * @param travelPendingState     旅游 pending 状态
 * @param travelPendingQuestion  旅游上轮追问
 * @param mcdSessionState        麦当劳会话状态名
 * @param recentMcdOrderId       本 session 最近麦当劳订单号
 * @param recentMcdOrderStatus   最近麦当劳订单状态
 */
public record RouteContext(
        String userId,
        String didiSessionState,
        boolean travelPending,
        String travelPendingState,
        String travelPendingQuestion,
        String mcdSessionState,
        String recentMcdOrderId,
        String recentMcdOrderStatus) {

    /** 无麦当劳会话时的默认状态名。 */
    public static final String MCD_IDLE = "IDLE";

    /**
     * 空上下文（全 IDLE）。
     *
     * @param userId 用户 ID
     * @return 默认上下文
     */
    public static RouteContext empty(String userId) {
        return new RouteContext(userId, "IDLE", false, "", "", MCD_IDLE, "", "");
    }
}
