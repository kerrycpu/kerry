package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 菜单模糊匹配，返回 Top3 候选。
 */
public final class McDonaldsMealMatcher {

    private static final int TOP_N = 3;

    private McDonaldsMealMatcher() {
    }

    /**
     * 按关键词匹配餐品，返回得分最高的 Top3。
     *
     * @param query   用户描述
     * @param catalog 全量菜单
     * @return 候选列表（1 条表示高置信唯一匹配）
     */
    public static List<McDonaldsMealOption> matchTop3(String query, List<McDonaldsMealOption> catalog) {
        if (query == null || query.isBlank() || catalog == null || catalog.isEmpty()) {
            return List.of();
        }
        String normalized = normalize(query);
        List<Scored> scored = new ArrayList<>();
        for (McDonaldsMealOption option : catalog) {
            int score = score(normalized, option);
            if (score > 0) {
                scored.add(new Scored(option, score));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed());
        List<McDonaldsMealOption> top = new ArrayList<>();
        for (int i = 0; i < Math.min(TOP_N, scored.size()); i++) {
            top.add(scored.get(i).option());
        }
        if (top.size() == 1 && scored.get(0).score() >= 80) {
            return top;
        }
        if (top.isEmpty()) {
            return fuzzyFallback(normalized, catalog);
        }
        return top;
    }

    private static List<McDonaldsMealOption> fuzzyFallback(String query, List<McDonaldsMealOption> catalog) {
        List<Scored> scored = new ArrayList<>();
        for (McDonaldsMealOption option : catalog) {
            String name = normalize(option.name());
            if (name.contains(query) || query.contains(name)) {
                scored.add(new Scored(option, 10));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed());
        List<McDonaldsMealOption> top = new ArrayList<>();
        for (int i = 0; i < Math.min(TOP_N, scored.size()); i++) {
            top.add(scored.get(i).option());
        }
        return top;
    }

    private static int score(String query, McDonaldsMealOption option) {
        String name = normalize(option.name());
        if (name.equals(query)) {
            return 100;
        }
        if (name.contains(query) || query.contains(name)) {
            return 70 + Math.min(query.length(), name.length());
        }
        int overlap = 0;
        for (String token : query.split("\\s+")) {
            if (token.length() >= 2 && name.contains(token)) {
                overlap += token.length();
            }
        }
        return overlap;
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replace("麦当劳", "")
                .replace("套餐", "套餐")
                .replaceAll("[，。！？、\\s]+", "")
                .trim();
    }

    private record Scored(McDonaldsMealOption option, int score) {
    }
}
