package com.example.demo.agent.memory.session;

import java.util.List;

/**
 * 最近一次任务的执行记录：LLM 拆了哪几步、每步结果。
 *
 * <p>供下一轮判断"用户是否在追加、调整同一任务"。complex 任务完成后同步到长期记忆。</p>
 *
 * @param taskId          UUID
 * @param description     任务描述（如"规划北京行程"）
 * @param complexity      "simple"（<5 步）或 "complex"（≥5 步）
 * @param steps           拆解步骤
 * @param similarTaskRef  从长期记忆搜到的相似任务引用；无则为 null
 */
public record WorkMemory(
        String taskId,
        String description,
        String complexity,
        List<Step> steps,
        String similarTaskRef) {

    public record Step(
            int step,
            String desc,
            String tool,
            String result,
            String status) {
        // status: "done" | "pending"
    }
}
