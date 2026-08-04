package com.example.demo.agent.skill.travel;

import java.util.Locale;
import java.util.Set;

/**
 * Travel 探索型任务上下文（挂在 Agent 侧会话，非固定步骤锁）。
 *
 * @param origin           出发地
 * @param destination      目的地
 * @param date             出发日期 yyyy-MM-dd 或口语
 * @param duration         游玩天数
 * @param city             城市（天气等）
 * @param capabilitiesCsv  已选能力 csv，如 ticket,weather
 * @param pendingAsk       上轮追问类型：menu / origin / empty
 * @param updatedAtMillis  更新时间
 */
public record TravelTaskContext(
        String origin,
        String destination,
        String date,
        String duration,
        String city,
        String capabilitiesCsv,
        String pendingAsk,
        long updatedAtMillis) {

    /**
     * @param now 当前时间毫秒
     * @return 空任务上下文
     */
    public static TravelTaskContext empty(long now) {
        return new TravelTaskContext("", "", "", "", "", "", "", now);
    }

    /**
     * @return 非空字段 trim 后的副本
     */
    public TravelTaskContext normalized(long now) {
        return new TravelTaskContext(
                nullToEmpty(origin),
                nullToEmpty(destination),
                nullToEmpty(date),
                nullToEmpty(duration),
                nullToEmpty(city),
                nullToEmpty(capabilitiesCsv),
                nullToEmpty(pendingAsk),
                now);
    }

    /**
     * @param field 槽位名
     * @param value 值
     * @param now   时间
     * @return 更新后的上下文
     */
    public TravelTaskContext withSlot(String field, String value, long now) {
        String v = value == null ? "" : value.trim();
        return switch (field == null ? "" : field.toLowerCase(Locale.ROOT)) {
            case "origin" -> new TravelTaskContext(v, destination, date, duration, city, capabilitiesCsv, pendingAsk, now);
            case "destination" -> new TravelTaskContext(origin, v, date, duration, city, capabilitiesCsv, pendingAsk, now);
            case "date" -> new TravelTaskContext(origin, destination, v, duration, city, capabilitiesCsv, pendingAsk, now);
            case "duration" -> new TravelTaskContext(origin, destination, date, v, city, capabilitiesCsv, pendingAsk, now);
            case "city" -> new TravelTaskContext(origin, destination, date, duration, v, capabilitiesCsv, pendingAsk, now);
            case "capabilities", "capabilitiescsv" ->
                    new TravelTaskContext(origin, destination, date, duration, city, v, pendingAsk, now);
            case "pendingask" ->
                    new TravelTaskContext(origin, destination, date, duration, city, capabilitiesCsv, v, now);
            default -> this;
        };
    }

    /**
     * @return 是否已选能力
     */
    public boolean hasCapabilities() {
        return capabilitiesCsv != null && !capabilitiesCsv.isBlank();
    }

    /**
     * @return 是否像进行中任务（有目的地或已选能力或待追问）
     */
    public boolean isActive() {
        return (destination != null && !destination.isBlank())
                || hasCapabilities()
                || (pendingAsk != null && !pendingAsk.isBlank());
    }

    /**
     * @return 已选能力集合（csv token）
     */
    public Set<String> capabilityTokens() {
        if (capabilitiesCsv == null || capabilitiesCsv.isBlank()) {
            return Set.of();
        }
        Set<String> known = Set.of(
                "all", "ticket", "guide", "weather", "poi", "hotel", "food", "route", "recommend");
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String part : capabilitiesCsv.split("[,，\\s]+")) {
            String token = part.trim().toLowerCase(Locale.ROOT);
            if (known.contains(token)) {
                out.add(token);
            }
        }
        return out;
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v.trim();
    }
}
