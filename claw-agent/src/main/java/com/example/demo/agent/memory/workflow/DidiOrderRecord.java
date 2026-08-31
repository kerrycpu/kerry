package com.example.demo.agent.memory.workflow;

/**
 * 本 session 内创建的滴滴订单记录，避免 LLM 从 RAG/历史对话误用旧订单号。
 *
 * @param orderId     订单号
 * @param origin      出发地
 * @param destination 目的地
 * @param carType     车型
 * @param status      状态摘要（如已下单、已取消）
 */
public record DidiOrderRecord(
        String orderId,
        String origin,
        String destination,
        String carType,
        String status) {
}
