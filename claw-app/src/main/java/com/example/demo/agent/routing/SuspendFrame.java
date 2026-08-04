package com.example.demo.agent.routing;

/**
 * 跨 Skill 挂起帧：记录被中断链路与恢复提示。
 *
 * @param route   挂起时的路由目标（如 CONTINUE_DIDI）
 * @param summary 恢复提示摘要
 */
public record SuspendFrame(AgentRoute route, String summary) {
}
