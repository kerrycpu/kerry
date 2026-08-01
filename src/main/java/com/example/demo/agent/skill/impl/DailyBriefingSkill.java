package com.example.demo.agent.skill.impl;

import com.example.demo.agent.skill.*;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 每日简报 Skill — 天气 + 新闻 + 股票 + 笑话，一份完整的早间推送。
 *
 * <p>触发词：简报、早报、每日简报、早上好</p>
 */
@Component
public class DailyBriefingSkill implements Skill {

    @Override
    public String name() { return "daily_briefing"; }

    @Override
    public String description() {
        return "每日简报、早报、今日要闻、早上好";
    }

    @Override
    public List<String> triggerKeywords() {
        return List.of("简报", "早报", "每日", "早上好", "早安");
    }

    @Override
    public SlotSchema slotSchema() {
        return new SlotSchema(List.of(
                new SlotSchema.SlotDef("city", "天气城市（如杭州），不填默认查不到天气", false),
                new SlotSchema.SlotDef("stocks", "关注股票，如 茅台,腾讯", false)
        ));
    }

    @Override
    public List<SkillStep> steps(SkillContext ctx) {
        List<SkillStep> steps = new ArrayList<>();

        // 1. 天气（有城市才查）
        if (!ctx.slot("city").isBlank()) {
            steps.add(new SkillStep("查天气", "weather",
                    "{\"city\":\"{slots.city}\"}",
                    StepImportance.OPTIONAL));
        }

        // 2. 新闻
        steps.add(new SkillStep("查新闻", "news",
                "{\"type\":\"国内\",\"count\":5}",
                StepImportance.OPTIONAL));

        // 3. 股票（有自选股才查）
        if (!ctx.slot("stocks").isBlank()) {
            steps.add(new SkillStep("查股票", "stock",
                    "{\"code\":\"{slots.stocks}\"}",
                    StepImportance.OPTIONAL));
        }

        // 4. 笑话
        steps.add(new SkillStep("讲笑话", "joke",
                "{}",
                StepImportance.OPTIONAL));

        return steps;
    }

    @Override
    public String summaryPrompt(SkillContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个贴心助手。请把以下查询结果整合为一份「早安简报」。\n\n");
        sb.append("风格：温暖简洁，带 emoji，像朋友早上打招呼。\n\n");

        sb.append("=== 查询结果 ===\n");
        for (SkillContext.StepResult r : ctx.stepResults()) {
            sb.append("\n【").append(r.stepName()).append("】");
            if (!r.success()) {
                sb.append("（未获取到）\n");
            } else {
                sb.append("\n").append(r.output()).append("\n");
            }
        }

        sb.append("\n=== 回复格式 ===\n");
        sb.append("标题：☀️ 早安！加上今天的日期和星期\n");
        sb.append("然后按顺序：天气 → 要闻 → 股票 → 每日一笑\n");
        sb.append("每段间空一行，总字数 300 字以内\n");
        sb.append("未查到的不提，不要编造数据\n");
        sb.append("末尾一句温暖的祝福\n");

        return sb.toString();
    }
}
