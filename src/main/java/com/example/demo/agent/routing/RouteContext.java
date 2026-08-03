package com.example.demo.agent.routing;

/**
 * 统一路由上下文快照（各 Skill 贡献者填充）。
 *
 * @param userId                 当前用户 ID
 * @param didiSessionState       滴滴会话状态名
 * @param didiOrigin             滴滴已填出发地（摘要，供 LLM 续聊）
 * @param didiDestination        滴滴已填目的地
 * @param didiCity               滴滴城市
 * @param travelPending          旅游 Skill 是否有 pending
 * @param travelPendingState     旅游 pending 状态
 * @param travelPendingQuestion  旅游上轮追问
 * @param mcdSessionState        麦当劳会话状态名
 * @param recentMcdOrderId       本 session 最近麦当劳订单号
 * @param recentMcdOrderStatus   最近麦当劳订单状态
 * @param recentDidiOrderId      本 session 最近可取消滴滴订单号
 * @param recentDidiOrderStatus  最近滴滴订单状态
 * @param culturePending         非遗 Culture 是否有进行中任务
 * @param culturePendingState    Culture pending 状态
 * @param culturePendingQuestion Culture 上轮追问
 */
public record RouteContext(
        String userId,
        String didiSessionState,
        String didiOrigin,
        String didiDestination,
        String didiCity,
        boolean travelPending,
        String travelPendingState,
        String travelPendingQuestion,
        String mcdSessionState,
        String recentMcdOrderId,
        String recentMcdOrderStatus,
        String recentDidiOrderId,
        String recentDidiOrderStatus,
        boolean culturePending,
        String culturePendingState,
        String culturePendingQuestion) {

    /** 无麦当劳会话时的默认状态名。 */
    public static final String MCD_IDLE = "IDLE";

    /**
     * 空上下文（全 IDLE）。
     *
     * @param userId 用户 ID
     * @return 默认上下文
     */
    public static RouteContext empty(String userId) {
        return new RouteContext(
                userId, "IDLE", "", "", "", false, "", "", MCD_IDLE, "", "", "", "",
                false, "", "");
    }

    /**
     * 本 session 是否有未取消的滴滴订单。
     *
     * @return true 表示有可取消滴滴单
     */
    public boolean hasCancellableDidiOrder() {
        return recentDidiOrderId != null && !recentDidiOrderId.isBlank()
                && (recentDidiOrderStatus == null || !recentDidiOrderStatus.contains("已取消"));
    }

    /**
     * 本 session 是否有未取消的麦当劳订单。
     *
     * @return true 表示有可取消麦当劳单
     */
    public boolean hasCancellableMcdOrder() {
        return recentMcdOrderId != null && !recentMcdOrderId.isBlank()
                && (recentMcdOrderStatus == null || !recentMcdOrderStatus.contains("已取消"));
    }
}
