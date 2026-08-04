package com.example.demo.agent.skill.culture;

import java.util.List;

/**
 * 本轮 Culture 能力规划结果。
 *
 * @param capabilities 要执行的能力（有序）
 * @param topic        主题（可空）
 * @param askUser      非空则本轮只追问
 * @param visualDesc   本轮可用的视觉描述（可空）
 */
public record CulturePlan(
        List<CultureCapability> capabilities,
        String topic,
        String askUser,
        String visualDesc) {

    /**
     * @param ask 追问文案
     * @return 仅追问的规划
     */
    public static CulturePlan ask(String ask) {
        return new CulturePlan(List.of(), "", ask, "");
    }
}
