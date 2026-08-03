package com.example.demo.agent.skill.travel;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.skill.impl.TravelSkill;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Travel 本轮能力规划：菜单/关键词优先，复杂句 LLM 兜底。
 */
@Slf4j
@Component
public class TravelCapabilityPlanner {

    private static final Pattern NATIONAL_DAY = Pattern.compile("国庆");
    private static final Pattern DURATION = Pattern.compile("(\\d{1,2})\\s*天");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * @param llmClient    LLM
     * @param objectMapper JSON
     */
    public TravelCapabilityPlanner(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 根据用户消息与已有任务上下文生成本轮规划。
     *
     * @param message 用户原文
     * @param ctx     已有上下文；可为 empty 态
     * @return 规划结果
     */
    public TravelPlan plan(String message, TravelTaskContext ctx) {
        TravelTaskContext base = ctx == null
                ? TravelTaskContext.empty(0L)
                : ctx;
        String trimmed = message == null ? "" : message.trim();
        // 合并追加时只认最后一段，避免「国庆…行程\n[用户追加] 3」被「行程」误判为攻略
        String reply = lastUserSegment(trimmed);

        // 纯天气追问优先（避免被当成出发地或菜单）
        if (isWeatherOnly(reply) || isWeatherOnly(trimmed)) {
            String weatherText = isWeatherOnly(reply) ? reply : trimmed;
            String dest = firstNonBlank(extractCityFromWeatherAsk(weatherText), base.destination(), "杭州");
            return new TravelPlan(List.of(TravelCapability.WEATHER), base.origin(), dest,
                    base.date(), base.duration(), "", false);
        }

        // 等待出发地
        if ("origin".equals(base.pendingAsk()) && base.hasCapabilities()
                && needsOrigin(base.capabilityTokens()) && blank(base.origin())) {
            if (looksLikePlace(reply)) {
                return executePlan(base, reply, base.destination(), base.date(), base.duration(),
                        tokensToCapabilities(base.capabilityTokens()));
            }
            return TravelPlan.ask("查车票需要出发地，你从哪出发？");
        }

        // 菜单选择：pendingAsk=menu / 数字短答时只解析 reply，不扫合并全文
        Set<String> menuCaps = TravelSkill.parseCapabilities(reply);
        boolean selectingMenu = isMenuSelection(reply, base, menuCaps);
        if (selectingMenu && !menuCaps.isEmpty()) {
            List<TravelCapability> caps = tokensToCapabilities(menuCaps);
            String dest = firstNonBlank(base.destination(), extractDestinationHint(trimmed));
            String date = firstNonBlank(base.date(), extractDateHint(trimmed));
            String duration = firstNonBlank(base.duration(), extractDurationHint(trimmed));
            if (needsOrigin(menuCaps) && blank(base.origin())) {
                return new TravelPlan(caps, "", dest, date, duration,
                        "查车票需要出发地，你从哪出发？", false);
            }
            String origin = firstNonBlank(base.origin(), "");
            return executePlan(base, origin, dest, date, duration, caps);
        }

        // 已有能力 + 短答当出发地
        if (base.hasCapabilities() && needsOrigin(base.capabilityTokens()) && blank(base.origin())
                && looksLikePlace(reply)) {
            return executePlan(base, reply, base.destination(), base.date(), base.duration(),
                    tokensToCapabilities(base.capabilityTokens()));
        }

        // 新开：抽槽后若无明确能力 → 菜单
        String dest = firstNonBlank(base.destination(), extractDestinationHint(trimmed));
        String date = firstNonBlank(base.date(), extractDateHint(trimmed));
        String duration = firstNonBlank(base.duration(), extractDurationHint(trimmed));

        if (blank(dest) && TravelIntent.detectMode(trimmed) == TravelIntent.Mode.EXPLORE) {
            return new TravelPlan(List.of(TravelCapability.GUIDE), "", "", date, duration, "", false);
        }

        if (blank(dest)) {
            TravelPlan llm = planByLlm(trimmed, base);
            if (llm != null) {
                return llm;
            }
            return TravelPlan.ask("请告诉我目的地");
        }

        // 有目的地、尚未选服务 → 菜单
        if (!base.hasCapabilities()) {
            return TravelPlan.menu(dest, date, duration);
        }

        List<TravelCapability> caps = tokensToCapabilities(base.capabilityTokens());
        if (caps.isEmpty()) {
            return TravelPlan.menu(dest, date, duration);
        }
        if (needsOrigin(base.capabilityTokens()) && blank(base.origin())) {
            return new TravelPlan(caps, "", dest, date, duration,
                    "查车票需要出发地，你从哪出发？", false);
        }
        return executePlan(base, base.origin(), dest, date, duration, caps);
    }

    /**
     * 取合并消息中最后一段用户追加；无标记时返回全文。
     *
     * @param text 可能含「[用户追加]」的合并文本
     * @return 最后一段
     */
    static String lastUserSegment(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String marker = "[用户追加]";
        int idx = text.lastIndexOf(marker);
        if (idx < 0) {
            return text.trim();
        }
        return text.substring(idx + marker.length()).trim();
    }

    private static boolean isMenuSelection(String reply, TravelTaskContext base, Set<String> menuCaps) {
        if (menuCaps.isEmpty()) {
            return false;
        }
        if ("menu".equals(base.pendingAsk())) {
            return true;
        }
        if (reply.matches("[1-5]")) {
            return true;
        }
        // 短口语选服务，排除「国庆…行程」类开场白
        return reply.length() <= 12
                && !reply.contains("国庆")
                && !reply.contains("规划")
                && !(reply.contains("行程") && reply.length() > 4);
    }

    private static String extractCityFromWeatherAsk(String m) {
        if (m.contains("北京")) {
            return "北京";
        }
        if (m.contains("上海")) {
            return "上海";
        }
        if (m.contains("杭州")) {
            return "杭州";
        }
        return "";
    }

    private TravelPlan executePlan(
            TravelTaskContext base, String origin, String dest, String date, String duration,
            List<TravelCapability> caps) {
        return new TravelPlan(
                caps,
                nullToEmpty(origin),
                nullToEmpty(dest),
                nullToEmpty(date),
                nullToEmpty(duration),
                "",
                false);
    }

    private TravelPlan planByLlm(String message, TravelTaskContext base) {
        try {
            String prompt = """
                    你是出行规划器。根据用户话返回 JSON：
                    {"capabilities":["ticket"|"weather"|"guide"|"poi"|"hotel"|"food"|"route"],
                    "origin":"","destination":"","date":"yyyy-MM-dd或空","duration":"","ask":"","show_menu":false}
                    capabilities 可多选；用户只要天气就只返回 weather；只要车票就只 ticket。
                    若缺目的地，ask 提问，capabilities 为空。
                    用户：%s
                    已知目的地：%s
                    """.formatted(message, base.destination());
            LlmResponse resp = llmClient.call(prompt);
            String json = extractJson(resp == null ? null : resp.content());
            JsonNode root = objectMapper.readTree(json);
            List<TravelCapability> caps = new ArrayList<>();
            if (root.path("capabilities").isArray()) {
                root.path("capabilities").forEach(n -> {
                    TravelCapability c = fromToken(n.asText(""));
                    if (c != null) {
                        caps.add(c);
                    }
                });
            }
            String ask = root.path("ask").asText("").trim();
            boolean showMenu = root.path("show_menu").asBoolean(false);
            String dest = firstNonBlank(root.path("destination").asText(""), base.destination());
            String origin = firstNonBlank(root.path("origin").asText(""), base.origin());
            String date = firstNonBlank(root.path("date").asText(""), base.date());
            String duration = firstNonBlank(root.path("duration").asText(""), base.duration());
            if (!ask.isBlank()) {
                return new TravelPlan(caps, origin, dest, date, duration, ask, false);
            }
            if (showMenu || (caps.isEmpty() && !dest.isBlank())) {
                return TravelPlan.menu(dest, date, duration);
            }
            if (caps.isEmpty()) {
                return null;
            }
            return new TravelPlan(caps, origin, dest, date, duration, "", false);
        } catch (Exception e) {
            log.warn("Travel 规划 LLM 失败: {}", e.getMessage());
            return null;
        }
    }

    static List<TravelCapability> tokensToCapabilities(Set<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        if (tokens.contains("all")) {
            return List.of(
                    TravelCapability.TICKET,
                    TravelCapability.GUIDE,
                    TravelCapability.POI,
                    TravelCapability.WEATHER,
                    TravelCapability.HOTEL,
                    TravelCapability.FOOD,
                    TravelCapability.ROUTE);
        }
        LinkedHashSet<TravelCapability> out = new LinkedHashSet<>();
        for (String t : tokens) {
            TravelCapability c = fromToken(t);
            if (c != null) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }

    private static TravelCapability fromToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return switch (token.trim().toLowerCase(Locale.ROOT)) {
            case "ticket" -> TravelCapability.TICKET;
            case "weather" -> TravelCapability.WEATHER;
            case "guide" -> TravelCapability.GUIDE;
            case "poi" -> TravelCapability.POI;
            case "hotel" -> TravelCapability.HOTEL;
            case "food" -> TravelCapability.FOOD;
            case "route" -> TravelCapability.ROUTE;
            default -> null;
        };
    }

    private static boolean needsOrigin(Set<String> tokens) {
        return tokens != null && (tokens.contains("ticket") || tokens.contains("route")
                || tokens.contains("all"));
    }

    private static boolean isWeatherOnly(String m) {
        String t = m.toLowerCase(Locale.ROOT);
        return (t.contains("天气") || t.contains("下雨") || t.contains("气温"))
                && !t.contains("规划") && !t.contains("行程") && !t.contains("车票");
    }

    private static boolean looksLikePlace(String m) {
        if (m == null || m.length() < 2 || m.length() > 12) {
            return false;
        }
        if (m.contains("天气") || m.contains("下雨") || m.contains("取消") || m.contains("确认")) {
            return false;
        }
        return TravelSkill.parseCapabilities(m).isEmpty();
    }

    private static String extractDestinationHint(String message) {
        if (message == null) {
            return "";
        }
        // 粗提：去X / X玩 / X旅游 / X行程
        Matcher m = Pattern.compile("去([\\u4e00-\\u9fa5]{2,6})|([\\u4e00-\\u9fa5]{2,6})(?:旅游|旅行|行程|玩)")
                .matcher(message);
        if (m.find()) {
            String g = m.group(1) != null ? m.group(1) : m.group(2);
            if (g != null && !g.contains("国庆") && !g.contains("周末")) {
                return g.replace("天", "");
            }
        }
        if (message.contains("北京")) {
            return "北京";
        }
        if (message.contains("上海")) {
            return "上海";
        }
        if (message.contains("杭州")) {
            return "杭州";
        }
        if (message.contains("广东")) {
            return "广东";
        }
        return "";
    }

    private static String extractDateHint(String message) {
        if (message == null) {
            return "";
        }
        if (NATIONAL_DAY.matcher(message).find()) {
            int year = LocalDate.now(ZONE).getYear();
            return year + "-10-01";
        }
        if (message.contains("明天")) {
            return LocalDate.now(ZONE).plusDays(1).toString();
        }
        return "";
    }

    private static String extractDurationHint(String message) {
        if (message == null) {
            return "";
        }
        Matcher m = DURATION.matcher(message);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    private static String extractJson(String raw) {
        if (raw == null) {
            return "{}";
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return raw.substring(start, end + 1);
        }
        return "{}";
    }

    private static boolean blank(String v) {
        return v == null || v.isBlank();
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
