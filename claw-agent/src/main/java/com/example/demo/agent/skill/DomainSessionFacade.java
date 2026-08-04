package com.example.demo.agent.skill;

import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.service.reply.ReplySender;

import java.io.IOException;

/**
 * 域会话清理与滴滴规则兜底（实现位于 claw-domain，由 Spring 注入）。
 */
public interface DomainSessionFacade {

    /**
     * 按路由决策清除域会话（旅游 pending / 滴滴 / 麦当劳 / 非遗串台等）。
     *
     * @param userId   用户 ID
     * @param decision 路由决策（调用方应已 sanitize）
     */
    void applyRouteClearFlags(String userId, RouteDecision decision);

    /**
     * 「清空记忆」时清除全部域侧会话与绑定。
     *
     * @param userId 用户 ID
     */
    void clearAll(String userId);

    /**
     * 滴滴规则兜底（LLM 路由失败时）。
     *
     * @param userId 用户 ID
     * @param text   用户原文
     * @param sender 回复出口
     * @return true 已接管
     * @throws IOException 发送失败
     */
    boolean tryDidiRuleFallback(String userId, String text, ReplySender sender) throws IOException;
}
