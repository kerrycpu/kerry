package com.example.demo.agent.skill;

/**
 * Chat Tool {@code skill_invoke} 的端口（实现位于 claw-domain）。
 */
public interface SkillInvokePort {

    /**
     * Skill 目录文案（供 {@code tool_list} 等展示）。
     *
     * @return 可执行 Skill 说明
     */
    static String catalogText() {
        return """
                可执行 Skill（多轮工作流，请用 skill_invoke 启动；只读查询仍用对应 query Tool）：
                - mcdonalds：bind=绑定账号 | order=点餐 | coupons=领券 | points=积分兑换 | query_order=查/取消订单 | continue=继续进行中流程
                - didi：estimate=估价叫车 | list_orders=我的订单 | cancel=取消订单 | continue=继续选车型/确认等
                - travel：plan=出行规划 | continue=继续回答追问
                """;
    }

    /**
     * 启动或继续域工作流。
     *
     * @param userId      用户 ID
     * @param userMessage 用户原文
     * @param skill       mcdonalds / didi / travel
     * @param action      动作名
     * @return 给 LLM 的结果摘要
     */
    String invoke(String userId, String userMessage, String skill, String action);

    /**
     * 用户是否有进行中的域 Skill 会话。
     *
     * @param userId 用户 ID
     * @return true 有活跃会话
     */
    boolean hasActiveSkillSession(String userId);
}
