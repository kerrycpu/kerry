package com.example.demo.agent.skill.culture;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Culture 本轮能力规划：规则优先，复杂句 LLM 兜底。
 */
@Slf4j
@Component
public class CultureCapabilityPlanner {

    private static final Pattern INTRO = Pattern.compile(
            "(?:介绍一下|介绍下|介绍|讲讲|讲解一下|讲解|什么是|了解一下|了解)(.+)");
    private static final Pattern TOPIC_TAIL = Pattern.compile(
            "(.+?)(?:的历史|的故事|文化|非遗|技艺)?$");

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /**
     * @param llmClient    LLM
     * @param objectMapper JSON
     */
    public CultureCapabilityPlanner(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 根据用户消息、视觉描述与已有上下文生成本轮规划。
     *
     * @param message    用户原文
     * @param visualDesc 视觉描述（可空）
     * @param ctx        已有上下文
     * @return 规划结果
     */
    public CulturePlan plan(String message, String visualDesc, CultureTaskContext ctx) {
        CultureTaskContext base = ctx == null ? CultureTaskContext.empty(0L) : ctx;
        String trimmed = message == null ? "" : message.trim();
        String reply = lastUserSegment(trimmed);
        String vision = firstNonBlank(visualDesc, base.lastVisualDesc());

        if (!vision.isBlank() && (reply.isBlank()
                || isIdentifyAsk(reply)
                || reply.length() <= 8)) {
            return new CulturePlan(
                    List.of(CultureCapability.IDENTIFY, CultureCapability.EXPLAIN),
                    firstNonBlank(base.topic(), ""),
                    "",
                    vision);
        }

        if ("topic".equals(base.pendingAsk()) && looksLikeTopic(reply)) {
            return new CulturePlan(
                    List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN),
                    reply,
                    "",
                    vision);
        }

        if (isInfluenceAsk(reply)) {
            String influenceTopic = firstNonBlank(extractTopic(reply), reply);
            return new CulturePlan(
                    List.of(CultureCapability.GRAPH_LOOKUP, CultureCapability.EXPLAIN),
                    influenceTopic,
                    "",
                    vision);
        }

        String topic = extractTopic(reply);
        if (!topic.isBlank() && isExplainAsk(reply)) {
            return new CulturePlan(
                    List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN),
                    topic,
                    "",
                    vision);
        }

        if (!topic.isBlank() && containsCultureSignal(reply)) {
            return new CulturePlan(
                    List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN),
                    topic,
                    "",
                    vision);
        }

        if (!base.topic().isBlank() && isExplainAsk(reply)) {
            return new CulturePlan(
                    List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN),
                    base.topic(),
                    "",
                    vision);
        }

        CulturePlan llm = planByLlm(reply, vision, base);
        if (llm != null) {
            return llm;
        }

        if (!vision.isBlank()) {
            return new CulturePlan(
                    List.of(CultureCapability.IDENTIFY, CultureCapability.EXPLAIN),
                    "",
                    "",
                    vision);
        }

        return CulturePlan.ask("请告诉我你想了解的非遗或传统文化主题，例如苏绣、京剧脸谱、剪纸。");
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

    private CulturePlan planByLlm(String message, String vision, CultureTaskContext base) {
        if (message.isBlank() && vision.isBlank()) {
            return null;
        }
        try {
            String prompt = """
                    你是非遗文化规划器。返回 JSON：
                    {"capabilities":["lookup"|"identify"|"explain"|"graph_lookup"],"topic":"","ask":""}
                    用户想了解非遗/传统文化时给 lookup+explain 并填 topic。
                    用户问影响、传播、传入、传到、源于等关系时给 graph_lookup+explain。
                    有图片描述且在问「是什么」时给 identify+explain。
                    主题不明时 ask 提问，capabilities 为空。
                    用户：%s
                    视觉描述：%s
                    已知主题：%s
                    """.formatted(message, vision, base.topic());
            LlmResponse resp = llmClient.call(prompt);
            String json = extractJson(resp == null ? null : resp.content());
            JsonNode root = objectMapper.readTree(json);
            List<CultureCapability> caps = new ArrayList<>();
            if (root.path("capabilities").isArray()) {
                root.path("capabilities").forEach(n -> {
                    CultureCapability c = fromToken(n.asText(""));
                    if (c != null) {
                        caps.add(c);
                    }
                });
            }
            String ask = root.path("ask").asText("").trim();
            String topic = firstNonBlank(root.path("topic").asText(""), base.topic());
            if (!ask.isBlank()) {
                return new CulturePlan(caps, topic, ask, vision);
            }
            if (caps.isEmpty() && topic.isBlank()) {
                return null;
            }
            List<CultureCapability> finalCaps = caps.isEmpty()
                    ? List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN)
                    : List.copyOf(caps);
            return new CulturePlan(finalCaps, topic, "", vision);
        } catch (Exception e) {
            log.warn("Culture 规划 LLM 失败: {}", e.getMessage());
            return null;
        }
    }

    private static CultureCapability fromToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return switch (token.trim().toLowerCase(Locale.ROOT)) {
            case "explain" -> CultureCapability.EXPLAIN;
            case "identify" -> CultureCapability.IDENTIFY;
            case "lookup" -> CultureCapability.LOOKUP;
            case "graph_lookup" -> CultureCapability.GRAPH_LOOKUP;
            default -> null;
        };
    }

    private static boolean isInfluenceAsk(String m) {
        return m.contains("影响") || m.contains("传播") || m.contains("传入")
                || m.contains("传到") || m.contains("源于");
    }

    private static boolean isExplainAsk(String m) {
        String t = m.toLowerCase(Locale.ROOT);
        return t.contains("介绍") || t.contains("讲解") || t.contains("讲讲")
                || t.contains("什么是") || t.contains("了解") || t.contains("故事")
                || t.contains("历史") || t.contains("非遗");
    }

    private static boolean isIdentifyAsk(String m) {
        return m.contains("这是什么") || m.contains("什么东西") || m.contains("识别")
                || m.contains("看看这") || m.equals("?") || m.equals("？");
    }

    private static boolean containsCultureSignal(String m) {
        return m.contains("非遗") || m.contains("文化") || m.contains("戏曲")
                || m.contains("刺绣") || m.contains("剪纸") || m.contains("脸谱")
                || m.contains("敦煌") || m.contains("苏绣") || m.contains("京剧");
    }

    private static boolean looksLikeTopic(String m) {
        return m != null && m.length() >= 2 && m.length() <= 16
                && !m.contains("打车") && !m.contains("点餐") && !m.contains("天气");
    }

    private static String extractTopic(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        Matcher intro = INTRO.matcher(message);
        if (intro.find()) {
            String raw = intro.group(1).trim()
                    .replaceAll("[？?。！!，,]+$", "");
            Matcher tail = TOPIC_TAIL.matcher(raw);
            if (tail.find()) {
                return cleanTopic(tail.group(1));
            }
            return cleanTopic(raw);
        }
        for (String known : List.of("苏绣", "京剧脸谱", "剪纸", "敦煌", "青花瓷", "木雕")) {
            if (message.contains(known)) {
                return known;
            }
        }
        return "";
    }

    private static String cleanTopic(String raw) {
        if (raw == null) {
            return "";
        }
        String t = raw.trim();
        if (t.startsWith("一下") || t.startsWith("下")) {
            t = t.replaceFirst("^一下|^下", "").trim();
        }
        return t.length() > 20 ? "" : t;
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
