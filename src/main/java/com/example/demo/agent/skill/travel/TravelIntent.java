package com.example.demo.agent.skill.travel;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 旅游 Skill 与 Chat 查票的路由边界解析。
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

    private static final Pattern DATE_HINT = Pattern.compile(
            "\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}|\\d{1,2}月\\d{1,2}|明天|后天|大后天|下周");

    private TravelIntent() {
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
     * Travel Skill 是否应追问游玩天数（仅多 day 规划场景）。
     *
     * @param message 用户原始消息
     * @return true 应问 duration
     */
    public static boolean shouldAskDuration(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        return m.contains("几天") || m.contains("天数") || m.contains("几日")
                || m.contains("攻略") || m.contains("行程") || m.contains("规划");
    }

    private static boolean hasDateHint(String message) {
        return DATE_HINT.matcher(message).find();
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
