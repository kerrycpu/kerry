package com.example.demo.agent.skill.impl;

import com.example.demo.agent.skill.*;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 今日运势 Skill — 星座运势 + 科技新闻 + 笑话，生成运势卡片。
 *
 * <p>触发词：运势、星座、运气、今日运势</p>
 */
@Component
public class DailyFortuneSkill implements Skill {

    @Override
    public String name() { return "daily_fortune"; }

    @Override
    public String description() {
        return "星座运势、今日运势、今天运气、查星座";
    }

    @Override
    public List<String> triggerKeywords() {
        return List.of("运势", "星座", "运气", "水瓶", "双鱼", "白羊", "金牛", "双子",
                "巨蟹", "狮子", "处女", "天秤", "天蝎", "射手", "摩羯", "fortune");
    }

    @Override
    public SlotSchema slotSchema() {
        return new SlotSchema(List.of(
                new SlotSchema.SlotDef("zodiac", "星座名（如水瓶座、金牛座）", true)
        ));
    }

    @Override
    public List<SkillStep> steps(SkillContext ctx) {
        List<SkillStep> steps = new ArrayList<>();

        // 1. 星座运势
        String zodiac = ctx.slot("zodiac").isBlank() ? "水瓶座" : ctx.slot("zodiac");
        steps.add(new SkillStep("查运势", "horoscope",
                "{\"sign\":\"" + zodiac + "\"}",
                StepImportance.REQUIRED));

        // 2. 科技新闻
        steps.add(new SkillStep("科技圈", "news",
                "{\"type\":\"科技\",\"count\":3}",
                StepImportance.OPTIONAL));

        // 3. 笑话
        steps.add(new SkillStep("每日一笑", "joke",
                "{}",
                StepImportance.OPTIONAL));

        return steps;
    }

    @Override
    public String summaryPrompt(SkillContext ctx) {
        String zodiac = ctx.slot("zodiac").isBlank() ? "水瓶座" : ctx.slot("zodiac");

        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个懂星座的贴心助手。请把以下查询结果整合为一份运势卡片。\n\n");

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
        sb.append("标题：").append(zodiac).append(" 今日运势\n");
        sb.append("然后：运势详情 → 科技圈 → 每日一笑\n");
        sb.append("每段间空一行，总字数 250 字以内\n");
        sb.append("运势部分用星星 ★ 表示等级\n");
        sb.append("末尾加一句：✨ 愿好运伴你一天！\n");

        return sb.toString();
    }
}
