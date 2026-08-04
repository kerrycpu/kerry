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
                missing.add(shortLabel(def.label()));
            }
        }
        return missing;
    }

    /**
     * 确认阶段展示文案；空则用执行器默认「已为你分析需求」。
     *
     * @param ctx 上下文
     * @return 自定义确认/菜单文案；null 表示默认
     */
    default String buildConfirmMessage(SkillContext ctx) {
        return null;
    }

    /**
     * 确认阶段非「确认/取消」时的处理（如菜单选 1/攻略）。
     *
     * @param ctx     上下文（可写槽位）
     * @param message 用户消息
     * @return EXECUTE 立即执行；HANDLED 已回复待继续；PASS 交默认确认逻辑
     */
    default ConfirmPhaseResult onConfirmPhaseMessage(SkillContext ctx, String message) {
        return ConfirmPhaseResult.PASS;
    }

    /**
     * 确认阶段自定义处理结果。
     */
    enum ConfirmPhaseResult {
        /** 未处理，走默认确认/取消 */
        PASS,
        /** 已回复用户，继续等待 */
        HANDLED,
        /** 槽位已就绪，立即执行步骤 */
        EXECUTE
    }

    /**
     * 槽位展示名去掉括号说明。
     *
     * @param label 原始 label
     * @return 短名
     */
    static String shortLabel(String label) {
        if (label == null || label.isBlank()) {
            return "";
        }
        int idx = label.indexOf('（');
        if (idx < 0) {
            idx = label.indexOf('(');
        }
        return idx > 0 ? label.substring(0, idx).trim() : label.trim();
    }
}
