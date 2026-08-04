package com.example.demo.agent.skill;

/**
 * 工作流中的一个步骤。
 *
 * @param name       步骤显示名，如 "查天气"
 * @param toolName   工具名（weather / train_ticket / amap / web_search / llm / didi）
 * @param inputExpr  输入表达式，支持 {slots.key} 和 {step.N.output} 占位符
 * @param importance REQUIRED（失败中断）或 OPTIONAL（失败跳过）
 */
public record SkillStep(
        String name,
        String toolName,
        String inputExpr,
        StepImportance importance
) {

    public enum StepImportance {
        /** 失败中断整个工作流 */
        REQUIRED,
        /** 失败跳过，继续执行后续步骤 */
        OPTIONAL
    }
}
