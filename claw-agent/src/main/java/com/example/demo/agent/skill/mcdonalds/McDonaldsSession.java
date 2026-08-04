package com.example.demo.agent.skill.mcdonalds;

import java.util.ArrayList;
import java.util.List;

/**
 * 麦当劳 Skill 会话快照。
 *
 * @param state             当前状态
 * @param subFlow           子流程 ORDER / BIND_COUPONS / POINTS_REDEEM
 * @param bindPhone         绑定中的手机号
 * @param beType            业务类型 1到店 2外送
 * @param storeCode         门店编码
 * @param beCode            BE 编码
 * @param addressId         外送地址 ID
 * @param cartJson          购物车 JSON
 * @param priceSummary      最近一次算价摘要
 * @param orderId           待支付/已创建订单号
 * @param payH5Url          支付链接
 * @param updatedAtMillis   更新时间戳
 */
public record McDonaldsSession(
        State state,
        String subFlow,
        String bindPhone,
        Integer beType,
        String storeCode,
        String beCode,
        String addressId,
        String cartJson,
        String priceSummary,
        String orderId,
        String payH5Url,
        long updatedAtMillis) {

    /** 会话状态。 */
    public enum State {
        IDLE,
        WAITING_BIND_PHONE,
        WAITING_BIND_OTP,
        WAITING_BIND_TOKEN,
        WAITING_SCENE,
        WAITING_ADDRESS,
        WAITING_STORE,
        WAITING_ITEMS,
        WAITING_ORDER_CONFIRM,
        WAITING_PAYMENT,
        DONE
    }

    /**
     * 创建 IDLE 会话。
     *
     * @param nowMillis 当前时间戳
     * @return 空闲会话
     */
    public static McDonaldsSession idle(long nowMillis) {
        return new McDonaldsSession(State.IDLE, "", "", null, "", "", "", "[]", "", "", "", nowMillis);
    }

    /**
     * 复制并更新状态与时间戳。
     *
     * @param newState  新状态
     * @param nowMillis 当前时间戳
     * @return 新会话
     */
    public McDonaldsSession withState(State newState, long nowMillis) {
        return new McDonaldsSession(newState, subFlow, bindPhone, beType, storeCode, beCode, addressId,
                cartJson, priceSummary, orderId, payH5Url, nowMillis);
    }

    /**
     * 复制并更新子流程。
     *
     * @param flow      子流程名
     * @param nowMillis 当前时间戳
     * @return 新会话
     */
    public McDonaldsSession withSubFlow(String flow, long nowMillis) {
        return new McDonaldsSession(state, flow, bindPhone, beType, storeCode, beCode, addressId,
                cartJson, priceSummary, orderId, payH5Url, nowMillis);
    }

    /**
     * 更新门店与业务类型。
     *
     * @param newStoreCode 门店编码
     * @param newBeCode    BE 编码
     * @param newBeType    1到店 2外送
     * @param nowMillis    时间戳
     * @return 新会话
     */
    public McDonaldsSession withStore(String newStoreCode, String newBeCode, int newBeType, long nowMillis) {
        return new McDonaldsSession(state, subFlow, bindPhone, newBeType, newStoreCode, newBeCode, addressId,
                cartJson, priceSummary, orderId, payH5Url, nowMillis);
    }

    /**
     * 更新外送地址 ID。
     *
     * @param newAddressId 地址 ID
     * @param nowMillis    时间戳
     * @return 新会话
     */
    public McDonaldsSession withAddressId(String newAddressId, long nowMillis) {
        return new McDonaldsSession(state, subFlow, bindPhone, beType, storeCode, beCode, newAddressId,
                cartJson, priceSummary, orderId, payH5Url, nowMillis);
    }

    /**
     * 更新购物车 JSON。
     *
     * @param newCartJson 购物车 JSON
     * @param nowMillis   时间戳
     * @return 新会话
     */
    public McDonaldsSession withCartJson(String newCartJson, long nowMillis) {
        return new McDonaldsSession(state, subFlow, bindPhone, beType, storeCode, beCode, addressId,
                newCartJson, priceSummary, orderId, payH5Url, nowMillis);
    }

    /**
     * 更新算价摘要。
     *
     * @param summary   摘要文本
     * @param nowMillis 时间戳
     * @return 新会话
     */
    public McDonaldsSession withPriceSummary(String summary, long nowMillis) {
        return new McDonaldsSession(state, subFlow, bindPhone, beType, storeCode, beCode, addressId,
                cartJson, summary, orderId, payH5Url, nowMillis);
    }

    /**
     * 更新订单与支付链接。
     *
     * @param newOrderId  订单号
     * @param newPayH5Url 支付链接
     * @param nowMillis   时间戳
     * @return 新会话
     */
    public McDonaldsSession withOrderPayment(String newOrderId, String newPayH5Url, long nowMillis) {
        return new McDonaldsSession(state, subFlow, bindPhone, beType, storeCode, beCode, addressId,
                cartJson, priceSummary, newOrderId, newPayH5Url, nowMillis);
    }

    /**
     * 是否进行中（非 IDLE/DONE）。
     *
     * @return true 表示多轮进行中
     */
    public boolean isActive() {
        return state != State.IDLE && state != State.DONE;
    }
}
