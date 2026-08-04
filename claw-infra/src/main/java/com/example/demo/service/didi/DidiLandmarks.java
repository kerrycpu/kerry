package com.example.demo.service.didi;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 常见地标 → 城市推断，解决「新街口」「中山陵」等无城市前缀地址被默认成杭州的问题。
 */
public final class DidiLandmarks {

    private static final List<String> KNOWN_CITIES = List.of(
            "杭州", "北京", "上海", "广州", "深圳", "成都", "武汉", "南京", "西安", "重庆",
            "苏州", "天津", "长沙", "郑州", "东莞", "青岛", "宁波", "佛山", "合肥", "无锡",
            "厦门", "福州", "济南", "昆明", "大连");

    /** 地标关键词 → 最可能城市（按国内常见认知） */
    private static final Map<String, String> LANDMARK_TO_CITY = Map.ofEntries(
            Map.entry("新街口", "南京"),
            Map.entry("中山陵", "南京"),
            Map.entry("夫子庙", "南京"),
            Map.entry("玄武湖", "南京"),
            Map.entry("西湖", "杭州"),
            Map.entry("高桥云港", "杭州"),
            Map.entry("国贸", "北京"),
            Map.entry("三里屯", "北京"),
            Map.entry("望京", "北京"),
            Map.entry("外滩", "上海"),
            Map.entry("陆家嘴", "上海"));

    /**
     * 口语/简称 → maps_textsearch 优先使用的完整 POI 名（避免「杭州西湖」等歧义）。
     */
    private static final Map<String, String> CANONICAL_POI = Map.of(
            "西湖", "杭州西湖风景名胜区",
            "高桥云港", "阿里巴巴高桥云港园区");

    /** 易歧义 canonical POI 的固定坐标（lng, lat），避免 textsearch 首条命中错误子 POI（如龙井村） */
    private static final Map<String, double[]> PINNED_COORDINATES = Map.of(
            "杭州西湖风景名胜区", new double[]{120.158108, 30.241651},
            "阿里巴巴高桥云港园区", new double[]{120.022268, 30.318366});

    private DidiLandmarks() {
    }

    /**
     * 从地址文本推断城市短名。
     *
     * @param address 地址或 POI 名
     * @return 城市短名；无法推断时 empty
     */
    public static Optional<String> inferCity(String address) {
        if (address == null || address.isBlank()) {
            return Optional.empty();
        }
        for (String city : KNOWN_CITIES) {
            if (address.contains(city)) {
                return Optional.of(city);
            }
        }
        for (Map.Entry<String, String> entry : LANDMARK_TO_CITY.entrySet()) {
            if (address.contains(entry.getKey())) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }

    /**
     * 推断城市；无匹配时返回默认城市（杭州）。
     *
     * @param address 地址
     * @return 城市短名
     */
    public static String inferCityOrDefault(String address) {
        return inferCity(address).orElse("杭州");
    }

    /**
     * 为无城市前缀的地址补全城市（explicitCity 优先，否则用地标推断）。
     *
     * @param address      原始地址
     * @param explicitCity 调用方传入的城市，如「南京」
     * @return 补全后的地址
     */
    public static String enrichAddress(String address, String explicitCity) {
        if (address == null || address.isBlank()) {
            return address;
        }
        String trimmed = address.trim();
        String cityHint = (explicitCity != null && !explicitCity.isBlank())
                ? explicitCity.trim()
                : inferCity(trimmed).orElse(null);
        String canonical = resolveCanonicalPoi(trimmed, cityHint);
        if (canonical != null) {
            return canonical;
        }
        for (String city : KNOWN_CITIES) {
            if (trimmed.contains(city)) {
                return trimmed;
            }
        }
        String city = cityHint;
        if (city == null || trimmed.startsWith(city)) {
            return trimmed;
        }
        return city + trimmed;
    }

    /**
     * 将简称解析为更精确的 POI 搜索词；无法解析时返回 null。
     *
     * @param address 原始或已带城市前缀的地址
     * @param city    推断/显式城市短名，可为 null
     * @return 完整 POI 名；无匹配时 null
     */
    static String resolveCanonicalPoi(String address, String city) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String trimmed = address.trim();
        for (Map.Entry<String, String> entry : CANONICAL_POI.entrySet()) {
            String landmark = entry.getKey();
            String canonical = entry.getValue();
            if (trimmed.equals(landmark) || trimmed.equals(city + landmark)) {
                return canonical;
            }
        }
        if (trimmed.contains("西湖") && !trimmed.contains("风景名胜")) {
            return "杭州西湖风景名胜区";
        }
        if (trimmed.contains("高桥云港") && !trimmed.contains("阿里巴巴")) {
            return "阿里巴巴高桥云港园区";
        }
        return null;
    }

    /**
     * 已知 canonical POI 的固定坐标；textsearch 常把「西湖风景名胜区」解析到龙井村等子 POI。
     *
     * @param address 完整 POI 名
     * @return [lng, lat]；无固定坐标时 empty
     */
    public static Optional<double[]> pinnedCoordinates(String address) {
        if (address == null || address.isBlank()) {
            return Optional.empty();
        }
        double[] coords = PINNED_COORDINATES.get(address.trim());
        return coords == null ? Optional.empty() : Optional.of(coords);
    }

    /**
     * 生成 geocode 候选关键词（含城市前缀变体）。
     *
     * @param address 原始地址
     * @return 去重后的候选列表，原始地址在前
     */
    public static List<String> geocodeKeywordVariants(String address) {
        Set<String> variants = new LinkedHashSet<>();
        if (address == null || address.isBlank()) {
            return List.of();
        }
        String trimmed = address.trim();
        Optional<String> city = inferCity(trimmed);
        String canonical = resolveCanonicalPoi(trimmed, city.orElse(null));
        if (canonical != null) {
            variants.add(canonical);
        }
        variants.add(trimmed);

        city.ifPresent(c -> {
            if (!trimmed.contains(c)) {
                variants.add(c + trimmed);
            }
        });

        for (Map.Entry<String, String> entry : LANDMARK_TO_CITY.entrySet()) {
            if (trimmed.contains(entry.getKey()) && !trimmed.contains(entry.getValue())) {
                variants.add(entry.getValue() + entry.getKey());
                if (!trimmed.equals(entry.getKey())) {
                    variants.add(entry.getValue() + trimmed);
                }
            }
        }

        if (trimmed.contains("西湖") && !variants.contains("杭州西湖风景名胜区")) {
            variants.add("杭州西湖风景名胜区");
        }
        String stripped = trimmed.replace("阿里巴巴", "").replace("园区", "").trim();
        if (stripped.length() >= 2) {
            variants.add(stripped);
        }
        return List.copyOf(variants);
    }

    /**
     * geocode 时按优先级尝试的城市列表。
     *
     * @param address 地址
     * @return 城市短名列表
     */
    public static List<String> geocodeCityCandidates(String address) {
        Set<String> cities = new LinkedHashSet<>();
        inferCity(address).ifPresent(cities::add);
        for (Map.Entry<String, String> entry : LANDMARK_TO_CITY.entrySet()) {
            if (address != null && address.contains(entry.getKey())) {
                cities.add(entry.getValue());
            }
        }
        cities.add(inferCityOrDefault(address));
        return List.copyOf(cities);
    }
}
