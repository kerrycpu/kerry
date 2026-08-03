package com.example.demo.agent.skill.impl;

import com.example.demo.agent.skill.*;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import com.example.demo.agent.skill.travel.TravelIntent;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 出行旅游 Skill —— 菜单式按需查询（攻略/车票/天气等）。
 */
@Component
public class TravelSkill implements Skill {

    @Override
    public String name() {
        return "travel";
    }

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
                new SlotSchema.SlotDef("origin", "出发地", false),
                new SlotSchema.SlotDef("destination", "目的地", false),
                new SlotSchema.SlotDef("city", "城市", false),
                new SlotSchema.SlotDef("date", "出发日期", false),
                new SlotSchema.SlotDef("duration", "游玩天数", false),
                new SlotSchema.SlotDef("budget", "预算", false),
                new SlotSchema.SlotDef("preference", "偏好", false),
                new SlotSchema.SlotDef("companion", "同行", false),
                new SlotSchema.SlotDef("people", "人数", false),
                new SlotSchema.SlotDef("capabilities", "需要的服务", false)
        ));
    }

    @Override
    public List<String> missingSlotsToAsk(SkillContext ctx) {
        TravelIntent.Mode mode = TravelIntent.detectMode(ctx.userMessage());
        boolean destUnknown = ctx.slot("destination").isBlank();
        List<String> toAsk = new ArrayList<>();

        return switch (mode) {
            case GUIDE, PLAN -> {
                // 有目的地就进菜单，不再追问出发地/日期
                if (destUnknown) {
                    toAsk.add("目的地");
                }
                yield toAsk;
            }
            case EXPLORE -> {
                if (ctx.slot("preference").isBlank() && ctx.slot("budget").isBlank()) {
                    toAsk.add("偏好或预算");
                }
                yield toAsk;
            }
        };
    }

    @Override
    public String buildConfirmMessage(SkillContext ctx) {
        String dest = ctx.slot("destination");
        String duration = ctx.slot("duration");
        StringBuilder sb = new StringBuilder("已了解");
        if (!dest.isBlank()) {
            sb.append("：").append(dest);
        }
        if (!duration.isBlank()) {
            sb.append(" · ").append(duration);
            if (!duration.contains("天") && !duration.contains("日")) {
                sb.append("天");
            }
        }
        sb.append("""

                你需要我帮你做什么？直接回复即可：
                1. 攻略行程
                2. 查天气
                3. 查车票
                4. 景点 / 酒店 / 美食
                5. 全都要

                也可直接说，例如「先看攻略和天气」。""");
        return sb.toString();
    }

    @Override
    public ConfirmPhaseResult onConfirmPhaseMessage(SkillContext ctx, String message) {
        if (message == null || message.isBlank()) {
            return ConfirmPhaseResult.PASS;
        }
        String trimmed = message.trim();

        // 已选定服务、缺出发地：本句当作出发地
        if (!ctx.slot("capabilities").isBlank()
                && needsOrigin(ctx.slot("capabilities"))
                && ctx.slot("origin").isBlank()) {
            if (trimmed.length() >= 2 && trimmed.length() <= 40
                    && !parseCapabilities(trimmed).contains("guide")) {
                ctx.putSlot("origin", trimmed);
                return ConfirmPhaseResult.EXECUTE;
            }
            try {
                if (ctx.sender() != null) {
                    ctx.sender().sendText(ctx.userId(), "查车票需要出发地，你从哪出发？");
                }
            } catch (IOException ignored) {
                // ignore
            }
            return ConfirmPhaseResult.HANDLED;
        }

        Set<String> caps = parseCapabilities(trimmed);
        if (caps.isEmpty()) {
            return ConfirmPhaseResult.PASS;
        }
        ctx.putSlot("capabilities", String.join(",", caps));

        if (needsOrigin(String.join(",", caps)) && ctx.slot("origin").isBlank()) {
            try {
                if (ctx.sender() != null) {
                    ctx.sender().sendText(ctx.userId(), "查车票需要出发地，你从哪出发？");
                }
            } catch (IOException ignored) {
                // ignore
            }
            return ConfirmPhaseResult.HANDLED;
        }
        return ConfirmPhaseResult.EXECUTE;
    }

    @Override
    public List<SkillStep> steps(SkillContext ctx) {
        List<SkillStep> steps = new ArrayList<>();
        boolean hasDest = !ctx.slot("destination").isBlank();
        Set<String> caps = resolveCapabilities(ctx.slot("capabilities"));
        if (caps.isEmpty()) {
            // 未选菜单时：GUIDE 默认攻略；否则全套
            TravelIntent.Mode mode = TravelIntent.detectMode(ctx.userMessage());
            if (mode == TravelIntent.Mode.GUIDE) {
                caps = Set.of("guide", "poi", "weather");
            } else if (mode == TravelIntent.Mode.EXPLORE) {
                caps = Set.of("recommend");
            } else {
                caps = Set.of("all");
            }
        }
        boolean all = caps.contains("all");
        boolean ticketOnly = !all && caps.size() == 1 && caps.contains("ticket");

        if (!hasDest && (all || caps.contains("recommend"))) {
            steps.add(new SkillStep("目的地推荐", "llm",
                    buildRecommendPrompt(ctx),
                    StepImportance.REQUIRED));
        }

        if (all || caps.contains("ticket")) {
            steps.add(new SkillStep("查车票", "train_ticket",
                    "{\"from\":\"{train_from}\",\"to\":\"{train_to}\",\"date\":\"{slots.date}\",\"train_type\":\"GD\",\"limit\":8}",
                    ticketOnly ? StepImportance.REQUIRED : StepImportance.OPTIONAL));
        }
        if (all || caps.contains("guide")) {
            String dest = hasDest ? "{slots.destination}" : "旅游";
            steps.add(new SkillStep("搜攻略", "web_search",
                    "{\"query\":\"" + dest + " 旅游攻略\"}",
                    StepImportance.OPTIONAL));
        }
        if (all || caps.contains("poi")) {
            steps.add(new SkillStep("搜景点", "amap",
                    "{\"action\":\"search\",\"keywords\":\"旅游景点\",\"city\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }
        if (hasDest && (all || caps.contains("weather"))) {
            steps.add(new SkillStep("查天气", "weather",
                    "{\"city\":\"{weather_city}\"}",
                    StepImportance.OPTIONAL));
        }
        if (all || caps.contains("hotel")) {
            steps.add(new SkillStep("搜酒店", "amap",
                    "{\"action\":\"search\",\"keywords\":\"酒店\",\"city\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }
        if (all || caps.contains("food")) {
            steps.add(new SkillStep("搜美食", "amap",
                    "{\"action\":\"search\",\"keywords\":\"美食\",\"city\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }
        if (all || caps.contains("route")) {
            steps.add(new SkillStep("路线规划", "amap",
                    "{\"action\":\"route\",\"origin\":\"{slots.origin}\",\"destination\":\"{slots.destination}\"}",
                    StepImportance.OPTIONAL));
        }
        return steps;
    }

    /**
     * 解析用户菜单选择。
     *
     * @param message 用户消息
     * @return 能力集合；无法识别时为空
     */
    public static Set<String> parseCapabilities(String message) {
        if (message == null || message.isBlank()) {
            return Set.of();
        }
        String m = message.trim().toLowerCase(Locale.ROOT);
        Set<String> caps = new LinkedHashSet<>();
        if (m.equals("5") || m.contains("全都要") || m.contains("全部") || m.contains("都要")
                || m.equals("确认") || m.equals("好的") || m.equals("可以")) {
            caps.add("all");
            return caps;
        }
        if (m.equals("1") || m.contains("攻略") || m.contains("行程")) {
            caps.add("guide");
        }
        if (m.equals("2") || m.contains("天气")) {
            caps.add("weather");
        }
        if (m.equals("3") || m.contains("车票") || m.contains("高铁") || m.contains("火车")) {
            caps.add("ticket");
        }
        if (m.equals("4") || m.contains("景点") || m.contains("酒店") || m.contains("美食")) {
            caps.add("poi");
            if (m.contains("酒店") || m.equals("4")) {
                caps.add("hotel");
            }
            if (m.contains("美食") || m.equals("4")) {
                caps.add("food");
            }
        }
        return caps;
    }

    /**
     * 从槽位还原能力集（支持已写入的 csv：ticket,weather）。
     *
     * <p>不可对 csv 再走 {@link #parseCapabilities}：后者只认「3/车票」等口语，
     * 会把 {@code ticket} 判空并错误回退为全套步骤。</p>
     *
     * @param slotValue capabilities 槽位值
     * @return 能力集合
     */
    public static Set<String> resolveCapabilities(String slotValue) {
        if (slotValue == null || slotValue.isBlank()) {
            return Set.of();
        }
        Set<String> known = Set.of(
                "all", "ticket", "guide", "weather", "poi", "hotel", "food", "route", "recommend");
        Set<String> fromCsv = new LinkedHashSet<>();
        for (String part : slotValue.split("[,，\\s]+")) {
            String token = part.trim().toLowerCase(Locale.ROOT);
            if (known.contains(token)) {
                fromCsv.add(token);
            }
        }
        if (!fromCsv.isEmpty()) {
            return fromCsv;
        }
        return parseCapabilities(slotValue);
    }

    private static boolean needsOrigin(String capabilitiesCsv) {
        if (capabilitiesCsv == null) {
            return false;
        }
        return capabilitiesCsv.contains("ticket")
                || capabilitiesCsv.contains("route")
                || capabilitiesCsv.contains("all");
    }

    private String buildRecommendPrompt(SkillContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户想出去玩但没有具体目的地。请根据以下信息推荐3-4个国内目的地：\n");
        sb.append("- 偏好: ").append(blankToUnlimited(ctx.slot("preference"))).append("\n");
        sb.append("- 预算: ").append(blankToUnlimited(ctx.slot("budget"))).append("\n");
        sb.append("\n每个推荐一行：「地点名 — 特色 — 大概费用」。末尾问想去哪个。");
        return sb.toString();
    }

    private static String blankToUnlimited(String value) {
        return value == null || value.isBlank() ? "不限" : value;
    }

    @Override
    public String summaryPrompt(SkillContext ctx) {
        boolean hasDest = !ctx.slot("destination").isBlank();
        boolean hasRecommendation = ctx.stepResults().stream()
                .anyMatch(r -> "目的地推荐".equals(r.stepName()) && r.success());

        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个出行助手。根据查询结果简洁回答用户所选服务，不要编造。\n\n");
        sb.append("用户原话：").append(ctx.userMessage()).append("\n");
        sb.append("已选服务：").append(ctx.slot("capabilities")).append("\n\n");
        sb.append("=== 查询结果 ===\n");

        for (SkillContext.StepResult r : ctx.stepResults()) {
            sb.append("\n【").append(r.stepName()).append("】");
            if (!r.success()) {
                sb.append("（失败）\n");
                if (r.output() != null && !r.output().isBlank()) {
                    sb.append(r.output()).append("\n");
                }
            } else {
                sb.append("\n").append(r.output()).append("\n");
            }
        }

        if (hasRecommendation && !hasDest) {
            sb.append("\n请列出推荐目的地，请用户选一个。\n");
        } else {
            sb.append("\n按用户需要的服务组织回复，总字数≤400。"
                    + "若车票步骤失败，须原样说明失败原因（如未开售/接口不可用），"
                    + "禁止改写成「暂未查到车票」这类含糊话。\n");
        }
        return sb.toString();
    }
}
