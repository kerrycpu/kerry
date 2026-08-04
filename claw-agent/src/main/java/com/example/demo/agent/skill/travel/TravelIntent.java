package com.example.demo.agent.skill.travel;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 旅游 Skill 与 Chat 查票的路由边界解析；v3 增加 GUIDE/PLAN/EXPLORE 模式。
 *
 * <p>单点查票走 {@code chat + train_ticket}；多步规划走 Travel Skill。
 * 供 {@link com.example.demo.agent.routing.contributor.TravelRouteContributor} 规则快路使用。</p>
 */
public final class TravelIntent {

    private static final List<String> TRAIN_KEYWORDS = List.of(
            "车票", "火车", "高铁", "动车", "12306", "班次", "余票", "车次", "铁路", "火车票");

    private static final List<String> PLANNING_KEYWORDS = List.of(
            "规划", "攻略", "行程", "旅游", "旅行", "出去玩", "去哪玩", "景点", "酒店", "美食",
            "玩几天", "游玩", "几日游", "自由行", "度假", "出游");

    private static final List<String> GUIDE_KEYWORDS = List.of(
            "攻略", "怎么玩", "有什么好玩", "值得去吗", "介绍一下", "好玩吗", "景点推荐");

    private static final List<String> EXPLORE_KEYWORDS = List.of(
            "去哪玩", "不知道去哪", "推荐个地方", "出去玩", "想出去", "随便玩玩", "有什么推荐");

    private static final List<String> PLAN_KEYWORDS = List.of(
            "规划", "行程安排", "帮我安排", "出游计划", "安排行程", "行程计划");

    private static final Pattern DATE_HINT = Pattern.compile(
            "\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}|\\d{1,2}月\\d{1,2}|明天|后天|大后天|下周|国庆|五一|春节");

    private static final Pattern DURATION_HINT = Pattern.compile(
            "(\\d{1,2})\\s*天|(\\d{1,2})\\s*日|([一二三四五六七八九十两]{1,3})\\s*日游|"
                    + "([一二三四五六七八九十两]{1,3})\\s*天|玩\\s*(\\d{1,2})\\s*天");

    private TravelIntent() {
    }

    /**
     * Travel 三种交互模式。
     */
    public enum Mode {
        /** 目的地攻略/咨询，不强制出发地 */
        GUIDE,
        /** 完整出行规划 */
        PLAN,
        /** 无目的地，先推荐 */
        EXPLORE
    }

    /**
     * 判定 Travel 模式（规则优先）。
     *
     * @param message 用户消息
     * @return 模式；非旅游意图时仍可能返回 PLAN（由路由层先过滤）
     */
    public static Mode detectMode(String message) {
        if (message == null || message.isBlank()) {
            return Mode.PLAN;
        }
        String m = message.trim();
        boolean hasDestHint = m.contains("去") || m.contains("到") || m.contains("游")
                || containsCityLike(m);
        boolean noDest = !hasDestHint && containsAny(m, EXPLORE_KEYWORDS);

        if (noDest || (containsAny(m, EXPLORE_KEYWORDS) && !hasDestHint)) {
            return Mode.EXPLORE;
        }
        // 明确规划词 → PLAN
        if (containsAny(m, PLAN_KEYWORDS)
                || (m.contains("行程") && (m.contains("安排") || DATE_HINT.matcher(m).find()))) {
            return Mode.PLAN;
        }
        // 攻略/怎么玩 → GUIDE（「三日游攻略」）
        if (containsAny(m, GUIDE_KEYWORDS)
                || (m.contains("日游") && m.contains("攻略"))
                || (m.contains("天") && m.contains("攻略"))) {
            return Mode.GUIDE;
        }
        // 「国庆北京5天行程」→ PLAN
        if (m.contains("行程") || (DATE_HINT.matcher(m).find() && DURATION_HINT.matcher(m).find())) {
            return Mode.PLAN;
        }
        if (containsAny(m, EXPLORE_KEYWORDS)) {
            return Mode.EXPLORE;
        }
        // 默认有目的地的旅游词 → PLAN（兼容旧行为，但槽位策略会更克制）
        return Mode.PLAN;
    }

    /**
     * 是否为多步旅游/行程规划意图。
     *
     * @param message 用户消息
     * @return true 应进 Travel Skill
     */
    public static boolean isTravelPlanningIntent(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String trimmed = message.trim();
        return containsAny(trimmed, PLANNING_KEYWORDS);
    }

    /**
     * 是否为单纯查火车票/高铁（不含规划意图）。
     *
     * @param message 用户消息
     * @return true 应走 Chat + train_ticket
     */
    public static boolean isTrainOnlyQuery(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if (isTravelPlanningIntent(message)) {
            return false;
        }
        return containsAny(message.trim(), TRAIN_KEYWORDS);
    }

    /**
     * 是否为单点出行/交通查询（含查票，或「A到B+日期」且无规划词）。
     *
     * @param message 用户消息
     * @return true 应走 Chat，不进 Travel Skill
     */
    public static boolean isSingleMobilityQuery(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if (isTravelPlanningIntent(message)) {
            return false;
        }
        if (isTrainOnlyQuery(message)) {
            return true;
        }
        String trimmed = message.trim();
        return trimmed.contains("到") && hasDateHint(trimmed);
    }

    /**
     * 进行中 pending 时是否应 clear + 新开规划（而非 continue 补槽/确认）。
     *
     * @param message 用户消息
     * @return true 表示新开规划
     */
    public static boolean isNewPlanRequest(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        String lower = m.toLowerCase(Locale.ROOT);
        if (lower.equals("确认") || lower.equals("取消") || lower.equals("算了") || lower.equals("好")
                || lower.equals("好的") || lower.equals("可以")) {
            return false;
        }
        if (com.example.demo.agent.routing.SkillNewFlowSignals.explicitRestart(m)
                && isTravelPlanningIntent(m)) {
            return true;
        }
        if ((m.contains("改成") || m.contains("改去") || m.contains("换成"))
                && isTravelPlanningIntent(m)) {
            return true;
        }
        return isTravelPlanningIntent(m)
                && m.length() >= 8
                && (m.contains("去") || m.contains("到"))
                && (m.contains("天") || m.contains("日") || m.contains("玩") || m.contains("行程"));
    }

    /**
     * 原文是否已带游玩天数。
     *
     * @param message 用户消息
     * @return true 已含天数
     */
    public static boolean messageHasDuration(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        return DURATION_HINT.matcher(message.trim()).find();
    }

    /**
     * PLAN 模式下 duration 槽为空时是否还应追问天数。
     *
     * <p>原文已有「3 天/三日游」则不再问；GUIDE/EXPLORE 默认不问。</p>
     *
     * @param message 用户原始消息
     * @return true 应问 duration
     */
    public static boolean shouldAskDuration(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        if (detectMode(message) != Mode.PLAN) {
            return false;
        }
        return !messageHasDuration(message);
    }

    private static boolean hasDateHint(String message) {
        return DATE_HINT.matcher(message).find();
    }

    private static boolean containsCityLike(String m) {
        // 粗判：常见城市/目的地词，避免「出去玩」被当成有目的地
        return m.length() >= 2 && (m.contains("北京") || m.contains("上海") || m.contains("广东")
                || m.contains("杭州") || m.contains("成都") || m.contains("西安") || m.contains("云南")
                || m.contains("海南") || m.contains("西藏") || m.contains("新疆") || m.contains("厦门")
                || m.contains("三亚") || m.contains("丽江") || m.contains("桂林"));
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
