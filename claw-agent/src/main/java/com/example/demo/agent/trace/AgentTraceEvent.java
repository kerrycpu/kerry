package com.example.demo.agent.trace;

/**
 * Agent 链路中的单步事件。
 *
 * @param offsetMs 相对本次消息处理开始的毫秒偏移
 * @param stage    阶段标识
 * @param text     有意义的正文；纯时间点步骤可为 {@code null}
 */
public record AgentTraceEvent(long offsetMs, String stage, String text) {
}
