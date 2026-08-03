package com.example.demo.agent.skill.travel;

import java.util.List;

/**
 * 本轮 Travel 能力规划结果。
 *
 * @param capabilities 要执行的能力（有序）
 * @param origin       出发地（可空）
 * @param destination  目的地（可空）
 * @param date         日期（可空）
 * @param duration     天数（可空）
 * @param askUser      非空则本轮只追问、不调 Tool
 * @param showMenu     是否展示服务菜单
 */
public record TravelPlan(
        List<TravelCapability> capabilities,
        String origin,
        String destination,
        String date,
        String duration,
        String askUser,
        boolean showMenu) {

    /**
     * @param ask 追问文案
     * @return 仅追问的规划
     */
    public static TravelPlan ask(String ask) {
        return new TravelPlan(List.of(), "", "", "", "", ask, false);
    }

    /**
     * @return 展示菜单
     */
    public static TravelPlan menu(String destination, String date, String duration) {
        return new TravelPlan(List.of(), "", nullToEmpty(destination), nullToEmpty(date),
                nullToEmpty(duration), "", true);
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v.trim();
    }
}
