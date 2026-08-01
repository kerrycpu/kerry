package com.example.demo.agent.skill.impl;

import com.example.demo.agent.skill.*;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import com.example.demo.agent.skill.travel.TravelIntent;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 出行旅游 Skill —— 天气 + 车票 + 攻略 + 景点/酒店/美食 + 路线。
 */
@Component
public class TravelSkill implements Skill {

    @Override
    public String name() { return "travel"; }

    @Override
    public String description() {
        return "出行旅游、出去玩、去旅游、做攻略、行程规划、旅游攻略、想去哪里玩、帮我规划一下旅行";
    }

    @Override
    public List<String> triggerKeywords() {
        return List.of("玩", "旅游", "旅行", "攻略", "行程", "规划", "出游");
    }

    @Override
    public SlotSchema slotSchema() {
        return new SlotSchema(List.of(
                new SlotSchema.SlotDef("origin", "出发地", true),
                new SlotSchema.SlotDef("destination", "目的地（不知道也可以，我们会推荐）", false),
                new SlotSchema.SlotDef("city", "目的地所在行政城市（景区由 LLM 自动推断，如千岛湖→淳安）", false),
                new SlotSchema.SlotDef("date", "出发日期（如2026-08-01）", false),
                new SlotSchema.SlotDef("duration", "游玩天数", false),
                new SlotSchema.SlotDef("budget", "预算（如穷游/2000以内/中等/豪华）", false),
                new SlotSchema.SlotDef("preference", "旅游偏好（如自然风光/美食/历史文化/休闲度假/冒险户外）", false),
                new SlotSchema.SlotDef("companion", "同行伙伴（如独自/情侣/朋友/亲子/父母）", false),
                new SlotSchema.SlotDef("people", "人数", false)
        ));
    }

    @Override
    public List<String> missingSlotsToAsk(SkillContext ctx) {
        List<String> toAsk = new ArrayList<>();
        if (ctx.slot("origin").isBlank()) {
            toAsk.add("出发地");
        }
        boolean destUnknown = ctx.slot("destination").isBlank();
        boolean planning = TravelIntent.isTravelPlanningIntent(ctx.userMessage());

        if (destUnknown) {
            if (ctx.slot("budget").isBlank()) {
                toAsk.add("预算（如穷游/2000以内/中等）");
            }
            if (ctx.slot("preference").isBlank()) {
                toAsk.add("偏好（自然/美食/文化/休闲）");
            }
            if (ctx.slot("date").isBlank()) {
                toAsk.add("出发日期");
            }
            if (ctx.slot("duration").isBlank()) {
                toAsk.add("游玩天数");
            }
            if (ctx.slot("companion").isBlank()) {
                toAsk.add("同行伙伴（独自/情侣/亲子等）");
            }
        } else if (planning) {
            if (ctx.slot("date").isBlank()) {
                toAsk.add("出发日期");
            }
            if (ctx.slot("duration").isBlank() && TravelIntent.shouldAskDuration(ctx.userMessage())) {
                toAsk.add("游玩天数");
            }
        }
        return toAsk;
    }

    @Override
    public List<SkillStep> steps(SkillContext ctx) {
        List<SkillStep> steps = new ArrayList<>();
        boolean hasDest = !ctx.slot("destination").isBlank();

        // 1. 没目的地 → 根据偏好推荐
        if (!hasDest) {
            steps.add(new SkillStep("目的地推荐", "llm",
                    buildRecommendPrompt(ctx),
                    StepImportance.REQUIRED));
        }

        // 2. 查车票（参数不全由 LLM 中控决定跳过或反问）
        steps.add(new SkillStep("查车票", "train_ticket",
                "{\"from\":\"{train_from}\",\"to\":\"{train_to}\",\"date\":\"{slots.date}\",\"train_type\":\"GD\",\"limit\":8}",
                StepImportance.OPTIONAL));

        // 3. 搜攻略
        steps.add(new SkillStep("搜攻略", "web_search",
                "{\"query\":\"{slots.destination} 旅游攻略\"}",
                StepImportance.OPTIONAL));

        // 4. 搜景点（常在此步推断 city，如庐山→九江）
        steps.add(new SkillStep("搜景点", "amap",
                "{\"action\":\"search\",\"keywords\":\"旅游景点\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 5. 查天气（放在景点之后，优先用 city 槽位；景区无 city 时由中控 FILL）
        if (hasDest) {
            steps.add(new SkillStep("查天气", "weather",
                    "{\"city\":\"{weather_city}\"}",
                    StepImportance.OPTIONAL));
        }

        // 6. 搜酒店
        steps.add(new SkillStep("搜酒店", "amap",
                "{\"action\":\"search\",\"keywords\":\"酒店\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 7. 搜美食
        steps.add(new SkillStep("搜美食", "amap",
                "{\"action\":\"search\",\"keywords\":\"美食\",\"city\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        // 8. 路线规划
        steps.add(new SkillStep("路线规划", "amap",
                "{\"action\":\"route\",\"origin\":\"{slots.origin}\",\"destination\":\"{slots.destination}\"}",
                StepImportance.OPTIONAL));

        return steps;
    }

    private String buildRecommendPrompt(SkillContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户想出去玩但没有具体目的地。请先问一句「你心里有没有特别想去的地方？有的话告诉我，我帮你详细规划」，");
        sb.append("然后再根据以下信息推荐3-4个国内目的地：\n");
        sb.append("- 偏好: ").append(ctx.slot("preference").isBlank() ? "不限" : ctx.slot("preference")).append("\n");
        sb.append("- 预算: ").append(ctx.slot("budget").isBlank() ? "不限" : ctx.slot("budget")).append("\n");
        sb.append("- 同行: ").append(ctx.slot("companion").isBlank() ? "不限" : ctx.slot("companion")).append("\n");
        sb.append("- 日期: ").append(ctx.slot("date").isBlank() ? "未定" : ctx.slot("date")).append("\n");
        sb.append("- 出发地: ").append(ctx.slot("origin").isBlank() ? "未定" : ctx.slot("origin")).append("\n");
        sb.append("- 时长: ").append(ctx.slot("duration").isBlank() ? "未定" : ctx.slot("duration") + "天").append("\n");
        sb.append("\n要求：每个推荐目的地一行，包含「地点名 — 特色亮点 — 大概费用」。末尾再问一句「想去哪个？或者有其他想法也可以告诉我」。");
        return sb.toString();
    }

    @Override
    public String summaryPrompt(SkillContext ctx) {
        boolean hasDest = !ctx.slot("destination").isBlank();
        boolean hasRecommendation = ctx.stepResults().stream()
                .anyMatch(r -> "目的地推荐".equals(r.stepName()) && r.success());

        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个出行规划助手。\n\n");

        if (hasRecommendation && !hasDest) {
            // 推荐模式：只有目的地推荐，没有后续查询
            sb.append("用户还不知道去哪里，你已经给出了目的地推荐。请按以下格式回复：\n\n");
            sb.append("【目的地推荐】\n");
            sb.append("- 列出推荐的目的地（直接引用查询结果）\n");
            sb.append("- 每行一个，含推荐理由\n\n");
            sb.append("【下一步】\n");
            sb.append("- 请用户选择一个目的地，选择后你会继续做详细规划（天气、车票、攻略、景点等）\n\n");
            sb.append("=== 查询结果 ===\n");
        } else {
            // 规划模式：有目的地，完整出行方案
            sb.append("用户需求：").append(ctx.userMessage()).append("\n\n");
            sb.append("=== 查询结果 ===\n");
        }

        for (SkillContext.StepResult r : ctx.stepResults()) {
            sb.append("\n【").append(r.stepName()).append("】");
            if (!r.success()) {
                sb.append("（未获取到）\n");
            } else {
                sb.append("\n").append(r.output()).append("\n");
            }
        }

        if (!hasRecommendation || hasDest) {
            sb.append("\n=== 回复格式要求 ===\n");
            sb.append("请严格按以下格式，整体简洁：\n\n");
            sb.append("【行程概览】一句话概括\n\n");
            sb.append("【交通】条目列表，未查到写「建议12306确认」\n\n");
            sb.append("【天气】温度 + 一句穿衣提醒\n\n");
            sb.append("【行程建议】短时间线 5-8 条，格式「上午 景点 — 说明」\n\n");
            sb.append("【美食】2-3 个已查到的，附位置\n\n");
            sb.append("【温馨提示】2-3 条实用提醒\n\n");
            sb.append("格式规则：不用表格，每段间空一行，总回复≤400字，未获取的标注「暂未查到」不要编造\n");
        }

        return sb.toString();
    }
}
