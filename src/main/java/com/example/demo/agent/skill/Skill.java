package com.example.demo.agent.skill;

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
}
