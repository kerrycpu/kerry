package com.example.demo.agent.skill.impl;

import com.example.demo.agent.skill.*;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 出行旅游 Skill —— 天气 + 车票 + 攻略 + 景点/酒店/美食 + 路线 + 打车。
 */
@Component
public class TravelSkill implements Skill {

    @Override
    public String name() { return "travel"; }

    @Override
    public String description() {
        return "出行旅游规划，包括查天气、订火车票、搜旅游攻略、查景点酒店美食、规划路线、预估打车费用";
    }

    @Override
    public SlotSchema slotSchema() {
        return new SlotSchema(List.of(
                new SlotSchema.SlotDef("origin", "出发地", true),
                new SlotSchema.SlotDef("destination", "目的地", true),
                new SlotSchema.SlotDef("date", "出发日期（如2026-08-01）", false),
                new SlotSchema.SlotDef("duration", "游玩天数", false),
                new SlotSchema.SlotDef("people", "人数", false)
        ));
    }

    @Override
    public List<SkillStep> steps(SkillContext ctx) {
        List<SkillStep> steps = new ArrayList<>();
        boolean hasDate = !ctx.slot("date").isBlank();
        boolean hasOrigin = !ctx.slot("origin").isBlank();

        // 1. 查天气（必做）
        steps.add(new SkillStep("查天气", "weather",
                "{\"city\":\"{slots.destination}\"}",
                StepImportance.REQUIRED));

        // 2. 查车票（有日期 + 有出发地才做）
        if (hasDate && hasOrigin) {
            steps.add(new SkillStep("查车票", "train_ticket",
                    "{\"from\":\"{slots.origin}\",\"to\":\"{slots.destination}\",\"date\":\"{slots.date}\"}",
                    StepImportance.OPTIONAL));
        }

        // 3. 搜攻略
        steps.add(new SkillStep("搜攻略", "web_search",
                "{\"query\":\"{slots.destination} 旅游攻略\"}",
                StepImportance.OPTIONAL));

        // 4. 搜景点
        steps.add(new SkillStep("搜景点", "amap",
                "{\"action\":\"search\",\"keywords\":\"旅游景点\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 5. 搜酒店
        steps.add(new SkillStep("搜酒店", "amap",
                "{\"action\":\"search\",\"keywords\":\"酒店\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 6. 搜美食
        steps.add(new SkillStep("搜美食", "amap",
                "{\"action\":\"search\",\"keywords\":\"美食\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 7. 路线规划（有出发地才做）
        if (hasOrigin) {
            steps.add(new SkillStep("路线规划", "amap",
                    "{\"action\":\"route\",\"origin\":\"{slots.origin}\",\"destination\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }

        // 8. 预估打车（有出发地才做）
        if (hasOrigin) {
            steps.add(new SkillStep("预估打车", "didi",
                    "{\"city\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }

        return steps;
    }

    @Override
    public String summaryPrompt(SkillContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个出行规划助手。请根据以下查询结果，为用户生成一份完整的出行方案。\n\n");
        sb.append("用户需求：").append(ctx.userMessage()).append("\n\n");
        sb.append("=== 查询结果 ===\n");

        for (SkillContext.StepResult r : ctx.stepResults()) {
            sb.append("\n【").append(r.stepName()).append("】");
            if (!r.success()) {
                sb.append("（未获取到）\n");
            } else {
                sb.append("\n").append(r.output()).append("\n");
            }
        }

        sb.append("\n=== 要求 ===\n");
        sb.append("- 用自然语言组织，分段清晰\n");
        sb.append("- 已获取的信息直接引用，未获取的标注「暂未查到」\n");
        sb.append("- 给出一个建议行程安排\n");
        sb.append("- 结尾可以给出温馨提示（天气提醒、出行建议等）\n");

        return sb.toString();
    }
}
