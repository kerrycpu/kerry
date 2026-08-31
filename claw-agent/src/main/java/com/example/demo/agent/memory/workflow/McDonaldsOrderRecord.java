package com.example.demo.agent.memory.workflow;

/**
 * 本 session 内创建的麦当劳订单记录，供查单/取消与路由上下文使用。
 *
 * @param orderId 订单号
 * @param summary 订单摘要（如待支付、已支付）
 * @param status  状态（待支付、已放弃支付、已取消、已支付等）
 */
public record McDonaldsOrderRecord(
        String orderId,
        String summary,
        String status) {
}
