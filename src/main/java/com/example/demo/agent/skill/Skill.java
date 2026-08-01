package com.example.demo.agent.skill;

import java.util.ArrayList;
import java.util.List;

/**
 * Skill 接口 —— 一个预定义的垂直领域工作流。
 *
 * <p>实现类只需定义：
 * <ol>
 *   <li>{@link #name()} 唯一标识</li>
 *   <li>{@link #description()} 语义匹配文本</li>
 *   <li>{@link #slotSchema()} 需要从用户消息中提取的槽位</li>
 *   <li>{@link #steps(SkillContext)} 工作流步骤（可用槽位值动态生成）</li>
 *   <li>{@link #summaryPrompt(SkillContext)} LLM 汇总模板</li>
 * </ol>
 */
public interface Skill {

    /** 唯一标识，如 "travel" */
    String name();

    /** 描述文本，用于语义匹配（embedding 相似度） */
    String description();

    /** 需要从用户消息中提取的槽位定义 */
    SlotSchema slotSchema();

    /** 工作流步骤列表，ctx 中已填充槽位值 */
    List<SkillStep> steps(SkillContext ctx);

    /** LLM 汇总 prompt 模板 */
    String summaryPrompt(SkillContext ctx);

    /**
     * 触发关键词（可选）：用户消息必须包含至少一个关键词，才会进入 embedding 匹配。
     * 返回空列表表示不做关键词过滤，直接走语义匹配。
     */
    default List<String> triggerKeywords() { return List.of(); }

    /**
     * 槽位提取后仍需向用户追问的项（标签列表）。
     *
     * <p>默认仅检查 {@link SlotSchema} 中 {@code required=true} 且仍为空的槽位；
     * 各 Skill 可覆盖以追加推荐信息（如 Travel 无目的地推荐流）。</p>
     *
     * @param ctx 已写入槽位的上下文
     * @return 需追问的标签，如「出发地」；空列表表示可进入确认
     */
    default List<String> missingSlotsToAsk(SkillContext ctx) {
        List<String> missing = new ArrayList<>();
        for (SlotSchema.SlotDef def : slotSchema().slots()) {
            if (def.required() && ctx.slot(def.key()).isBlank()) {
                missing.add(def.label());
            }
        }
        return missing;
    }
}
