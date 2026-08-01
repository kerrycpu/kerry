package com.example.demo.agent.skill;

import com.example.demo.agent.skill.SkillStep.StepImportance;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SkillExecutor 步骤恢复逻辑测试。
 */
class SkillExecutorResolveStartTest {

    @Test
    void resolveStartIndex_skipsCompletedStepsByName() {
        SkillContext ctx = new SkillContext("user", "去黄山");
        ctx.addStepResult(new SkillContext.StepResult(
                "目的地推荐", "llm", "", "推荐黄山...", true));

        List<SkillStep> newSteps = List.of(
                new SkillStep("查车票", "train_ticket", "{}", StepImportance.OPTIONAL),
                new SkillStep("搜攻略", "web_search", "{}", StepImportance.OPTIONAL));

        assertEquals(0, SkillExecutor.resolveStartIndex(newSteps, ctx));
    }

    @Test
    void resolveStartIndex_resumesAfterSuccessfulStep() {
        SkillContext ctx = new SkillContext("user", "去黄山");
        ctx.addStepResult(new SkillContext.StepResult(
                "查车票", "train_ticket", "{}", "G123 有票", true));

        List<SkillStep> steps = List.of(
                new SkillStep("查车票", "train_ticket", "{}", StepImportance.OPTIONAL),
                new SkillStep("搜攻略", "web_search", "{}", StepImportance.OPTIONAL));

        assertEquals(1, SkillExecutor.resolveStartIndex(steps, ctx));
    }

    @Test
    void resolveStartIndex_retriesFailedOptionalStep() {
        SkillContext ctx = new SkillContext("user", "去黄山");
        ctx.addStepResult(new SkillContext.StepResult(
                "查车票", "train_ticket", "{}", "错误：缺少日期", false));

        List<SkillStep> steps = List.of(
                new SkillStep("查车票", "train_ticket", "{}", StepImportance.OPTIONAL),
                new SkillStep("搜攻略", "web_search", "{}", StepImportance.OPTIONAL));

        assertEquals(0, SkillExecutor.resolveStartIndex(steps, ctx));
    }
}
