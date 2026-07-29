package com.example.demo.agent.skill;

import java.util.List;

/**
 * 槽位定义 —— 描述需要从用户消息中提取的结构化信息。
 *
 * @param slots 槽位列表
 */
public record SlotSchema(List<SlotDef> slots) {

    /**
     * 单个槽位定义。
     *
     * @param key      槽位键名，如 "origin"
     * @param label    中文标签，如 "出发地"
     * @param required 是否必填
     */
    public record SlotDef(String key, String label, boolean required) {}

    /** 构建给 LLM 的槽位提取 prompt */
    public String toPromptSnippet() {
        StringBuilder sb = new StringBuilder();
        for (SlotDef slot : slots) {
            sb.append("  - ").append(slot.key())
                    .append(": ").append(slot.label());
            if (slot.required()) {
                sb.append("（必填）");
            }
            sb.append("\n");
        }
        return sb.toString();
    }
}
