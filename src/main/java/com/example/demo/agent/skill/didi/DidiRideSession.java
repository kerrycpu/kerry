package com.example.demo.agent.skill.didi;

/**
 * 滴滴 Skill 会话状态与槽位。
 *
 * @param state                当前状态机节点
 * @param origin               出发地
 * @param destination          目的地
 * @param city                 城市（可选）
 * @param carType              用户选择的车型
 * @param orderId              查单/取消目标订单号
 * @param pendingCancelOrderId 待确认取消的订单号
 * @param updatedAtMillis      最后更新时间（TTL 判定）
 */
public record DidiRideSession(
        State state,
        String origin,
        String destination,
        String city,
        String carType,
        String orderId,
        String pendingCancelOrderId,
        long updatedAtMillis) {

    /**
     * 滴滴 Skill 状态机节点。
     */
    public enum State {
        /** 无进行中会话 */
        IDLE,
        /**
         * 已收到部分起终点，等待用户补全另一侧。
         * <p>必须算 active，否则短句「杭州东」会被路由成闲聊。</p>
         */
        WAITING_ROUTE_SLOTS,
        /** 已解析 POI，等待用户确认上下车点 */
        WAITING_LOCATION_CONFIRM,
        /** 估价完成，等待用户选车型 */
        WAITING_CAR_TYPE,
        /**
         * 估价成功但环境不支持选车下单（如沙箱无车型文案）；
         * 仍可追问车型、改点或取消，不算 DONE。
         */
        ESTIMATE_LIMITED,
        /** 已选车型，等待用户确认订单信息后再下单 */
        WAITING_ORDER_CONFIRM,
        /** 等待用户确认取消订单 */
        WAITING_CANCEL_CONFIRM,
        /** 本轮流程结束 */
        DONE
    }

    /**
     * 创建空闲会话。
     *
     * @param nowMillis 当前时间戳
     * @return 空闲会话
     */
    public static DidiRideSession idle(long nowMillis) {
        return new DidiRideSession(State.IDLE, "", "", "", "", "", "", nowMillis);
    }

    /**
     * 复制并更新状态与时间戳。
     *
     * @param newState  新状态
     * @param nowMillis 当前时间戳
     * @return 新会话对象
     */
    public DidiRideSession withState(State newState, long nowMillis) {
        return new DidiRideSession(newState, origin, destination, city, carType, orderId,
                pendingCancelOrderId, nowMillis);
    }

    /**
     * 复制并更新槽位。
     *
     * @param newOrigin      出发地
     * @param newDestination 目的地
     * @param newCity        城市
     * @param nowMillis      当前时间戳
     * @return 新会话对象
     */
    public DidiRideSession withRoute(String newOrigin, String newDestination, String newCity, long nowMillis) {
        return new DidiRideSession(state, newOrigin, newDestination, newCity, carType, orderId,
                pendingCancelOrderId, nowMillis);
    }

    /**
     * 复制并更新已选车型。
     *
     * @param newCarType 车型名
     * @param nowMillis  当前时间戳
     * @return 新会话对象
     */
    public DidiRideSession withCarType(String newCarType, long nowMillis) {
        return new DidiRideSession(state, origin, destination, city,
                newCarType == null ? "" : newCarType, orderId, pendingCancelOrderId, nowMillis);
    }
}
