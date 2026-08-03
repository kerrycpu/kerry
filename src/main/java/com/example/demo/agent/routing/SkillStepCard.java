package com.example.demo.agent.routing;

import java.util.List;

/**
 * Skill 当前步骤自描述（喂给 LLM-First 路由）。
 *
 * @param skill            didi / mcdonalds / travel
 * @param state            会话状态名
 * @param waitingFor       本步在等什么（自然语言）
 * @param acceptExamples   匹配示例
 * @param rejectExamples   不匹配示例
 * @param onMatchActions   匹配后允许的 action 名
 */
public record SkillStepCard(
        String skill,
        String state,
        String waitingFor,
        List<String> acceptExamples,
        List<String> rejectExamples,
        List<String> onMatchActions) {

    /**
     * 渲染为 prompt 段落。
     *
     * @return 多行文本
     */
    public String toPromptBlock() {
        return """
                - skill=%s state=%s
                  waiting_for: %s
                  accept: %s
                  reject: %s
                  actions: %s""".formatted(
                nullToDash(skill),
                nullToDash(state),
                nullToDash(waitingFor),
                join(acceptExamples),
                join(rejectExamples),
                join(onMatchActions));
    }

    private static String join(List<String> items) {
        if (items == null || items.isEmpty()) {
            return "—";
        }
        return String.join("；", items);
    }

    private static String nullToDash(String v) {
        return v == null || v.isBlank() ? "—" : v;
    }
}
