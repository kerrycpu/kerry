package com.example.demo.agent.skill.culture;

import com.example.demo.service.culture.CultureEdge;
import com.example.demo.service.culture.CultureGraphService;
import com.example.demo.service.culture.HeritageEntry;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.service.culture.HeritageCatalogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Culture Capability 执行器：按规划检索/识图/讲解，不跑固定步骤链。
 */
@Slf4j
@Component
public class CultureCapabilityExecutor {

    private final CultureTaskStore taskStore;
    private final CultureCapabilityPlanner planner;
    private final HeritageCatalogService catalog;
    private final SourceVerificationSkill sourceVerificationSkill;
    private final MemoryService memoryService;
    private final CultureGraphService graph;
    private final ToolRegistry toolRegistry;
    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * @param taskStore     任务存储
     * @param planner       规划器
     * @param catalog       种子目录
     * @param toolRegistry  工具（web_search 降级）
     * @param llmClient     LLM
     * @param objectMapper  JSON
     * @param clock         时钟
     */
    public CultureCapabilityExecutor(
            CultureTaskStore taskStore,
            CultureCapabilityPlanner planner,
            HeritageCatalogService catalog,
            SourceVerificationSkill sourceVerificationSkill,
            ToolRegistry toolRegistry,
            LlmClient llmClient,
            ObjectMapper objectMapper,
            Clock clock) {
        this(taskStore, planner, catalog, sourceVerificationSkill, toolRegistry, llmClient, objectMapper, clock, null, null);
    }

    /**
     * @param taskStore     任务存储
     * @param planner       规划器
     * @param catalog       种子目录
     * @param sourceVerificationSkill 来源核验
     * @param toolRegistry  工具（web_search 降级）
     * @param llmClient     LLM
     * @param objectMapper  JSON
     * @param clock         时钟
     * @param memoryService 长期/知识库记忆，可空
     * @param graph         文化关系图，可空
     */
    @Autowired
    public CultureCapabilityExecutor(
            CultureTaskStore taskStore,
            CultureCapabilityPlanner planner,
            HeritageCatalogService catalog,
            SourceVerificationSkill sourceVerificationSkill,
            ToolRegistry toolRegistry,
            LlmClient llmClient,
            ObjectMapper objectMapper,
            Clock clock,
            MemoryService memoryService,
            CultureGraphService graph) {
        this.taskStore = taskStore;
        this.planner = planner;
        this.catalog = catalog;
        this.sourceVerificationSkill = sourceVerificationSkill;
        this.memoryService = memoryService;
        this.graph = graph;
        this.toolRegistry = toolRegistry;
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 处理 Culture 新开或续聊。
     *
     * @param userId     用户 ID
     * @param message    用户消息
     * @param visualDesc 视觉描述（可空）
     * @param sender     回复出口
     * @return true 已处理
     * @throws IOException 发送失败
     */
    public boolean handle(String userId, String message, String visualDesc, ReplySender sender)
            throws IOException {
        long now = clock.millis();
        CultureTaskContext ctx = taskStore.get(userId).orElse(CultureTaskContext.empty(now));
        CulturePlan plan = planner.plan(message, visualDesc, ctx);
        log.info("Culture Capability 规划 userId={} caps={} topic={} ask={}",
                userId, plan.capabilities(), plan.topic(), plan.askUser());

        if (plan.askUser() != null && !plan.askUser().isBlank()) {
            CultureTaskContext updated = ctx.withSlot("pendingAsk", "topic", now);
            if (!plan.visualDesc().isBlank()) {
                updated = updated.withSlot("lastVisualDesc", plan.visualDesc(), now);
            }
            taskStore.save(userId, updated);
            sender.sendText(userId, plan.askUser());
            return true;
        }

        if (plan.capabilities().isEmpty()) {
            sender.sendText(userId, "暂时无法理解文化探索需求，请说说想了解的非遗主题。");
            return true;
        }

        if (plan.capabilities().contains(CultureCapability.GRAPH_LOOKUP)) {
            return handleGraphLookup(userId, message, plan, ctx, now, sender);
        }

        String topic = plan.topic();
        String vision = plan.visualDesc();
        String identifyNote = "";
        String knowledge = "";

        for (CultureCapability cap : plan.capabilities()) {
            switch (cap) {
                case IDENTIFY -> {
                    IdentifyResult id = identify(vision);
                    if (!id.topic().isBlank()) {
                        topic = id.topic();
                    }
                    identifyNote = id.note();
                    if (!id.category().isBlank()) {
                        ctx = ctx.withSlot("category", id.category(), now);
                    }
                }
                case LOOKUP -> {
                    Optional<HeritageEntry> entry = catalog.findByNameOrAlias(topic);
                    if (entry.isPresent()) {
                        knowledge = formatEntry(entry.get());
                    }
                }
                case GRAPH_LOOKUP, EXPLAIN -> {
                    // GRAPH_LOOKUP 在上方提前返回；EXPLAIN 在循环外统一讲解
                }
            }
        }

        if (topic.isBlank() && !vision.isBlank()) {
            IdentifyResult id = identify(vision);
            topic = id.topic();
            identifyNote = id.note();
        }

        if (knowledge.isBlank() && !topic.isBlank()
                && plan.capabilities().contains(CultureCapability.LOOKUP)) {
            String lookupTopic = topic;
            knowledge = catalog.findByNameOrAlias(lookupTopic).map(this::formatEntry).orElse("");
        } else if (knowledge.isBlank() && !topic.isBlank()) {
            knowledge = catalog.findByNameOrAlias(topic).map(this::formatEntry).orElse("");
        }

        if (knowledge.isBlank() && !topic.isBlank() && memoryService != null) {
            knowledge = memoryService.buildKnowledgeContext(null, topic);
        }

        SourceVerificationResult verification = sourceVerificationSkill.verify(userId, topic, knowledge);
        String reply = explain(topic, identifyNote, knowledge, verification, vision, message);
        CultureTaskContext saved = ctx
                .withSlot("topic", topic, now)
                .withSlot("lastVisualDesc", vision, now)
                .withSlot("pendingAsk", "", now);
        taskStore.save(userId, saved);
        sender.sendText(userId, reply);
        return true;
    }

    /**
     * 按图中已入库边回答影响/传播问句；图不可用或没有边时直接回复，不走搜索或名录冒充。
     *
     * @param userId  用户 ID
     * @param message 用户原话
     * @param plan    本轮规划
     * @param ctx     会话上下文
     * @param now     当前时间
     * @param sender  回复出口
     * @return 始终 true
     * @throws IOException 发送失败
     */
    private boolean handleGraphLookup(
            String userId,
            String message,
            CulturePlan plan,
            CultureTaskContext ctx,
            long now,
            ReplySender sender) throws IOException {
        if (graph == null || !graph.isAvailable()) {
            sender.sendText(userId, "图谱暂不可用。");
            return true;
        }
        List<CultureEdge> edges = graph.findEdgesMentionedIn(message);
        if (edges.isEmpty()) {
            sender.sendText(userId, "图里还没有这条关系。");
            return true;
        }
        String knowledge = formatEdges(edges);
        String topic = plan.topic();
        String reply = explainGraph(topic, knowledge, message);
        CultureTaskContext saved = ctx
                .withSlot("topic", topic, now)
                .withSlot("pendingAsk", "", now);
        taskStore.save(userId, saved);
        sender.sendText(userId, reply);
        return true;
    }

    private IdentifyResult identify(String visualDesc) {
        if (visualDesc == null || visualDesc.isBlank()) {
            return new IdentifyResult("", "", "");
        }
        // 种子关键词快路径
        for (String known : new String[]{"京剧脸谱", "脸谱", "苏绣", "剪纸", "窗花", "青花瓷"}) {
            if (visualDesc.contains(known)) {
                String topic = switch (known) {
                    case "脸谱" -> "京剧脸谱";
                    case "窗花" -> "剪纸";
                    default -> known;
                };
                return new IdentifyResult(topic, "", "根据画面描述，更接近「" + topic + "」。");
            }
        }
        try {
            String prompt = """
                    根据图片描述判断是否为中国非遗/传统文化相关对象。
                    只返回 JSON：{"topic":"名称或空","category":"门类或空","note":"一句依据"}
                    不确定时 topic 填最可能名称，note 写「可能是…」。
                    描述：%s
                    """.formatted(visualDesc);
            LlmResponse resp = llmClient.call(prompt);
            JsonNode root = objectMapper.readTree(extractJson(resp == null ? null : resp.content()));
            return new IdentifyResult(
                    root.path("topic").asText("").trim(),
                    root.path("category").asText("").trim(),
                    root.path("note").asText("").trim());
        } catch (Exception e) {
            log.warn("Culture IDENTIFY 失败: {}", e.getMessage());
            return new IdentifyResult("", "", "暂时无法准确识别，先根据画面作文化向讲解。");
        }
    }

    private String searchFallback(String topic) {
        try {
            String json = "{\"query\":\"" + topic.replace("\"", "") + " 非物质文化遗产\"}";
            String result = toolRegistry.execute("web_search", json);
            return result == null ? "" : result;
        } catch (Exception e) {
            log.warn("Culture web_search 降级失败: {}", e.getMessage());
            return "";
        }
    }

    private String explain(
            String topic,
            String identifyNote,
            String knowledge,
            SourceVerificationResult verification,
            String vision,
            String userMessage) {
        try {
            String prompt = """
                    你是 AI 非遗文化讲解员。用中文回复用户，语气亲切有故事感，不要像词条堆砌。
                    尽量包含：名称、门类、地域、历史背景、特点/工艺、文化意义；（可选）现代发展。
                    有识图说明时先简要说明「更接近什么」及依据，勿假装百分之百确定。
                    主题：%s
                    识图说明：%s
                    知识上下文：%s
                    来源核验结果：%s
                    视觉描述：%s
                    用户原话：%s
                    """.formatted(
                    blank(topic), blank(identifyNote), blank(knowledge), formatVerification(verification),
                    blank(vision), blank(userMessage));
            LlmResponse resp = llmClient.call(prompt);
            String content = resp == null ? null : resp.content();
            if (content != null && !content.isBlank()) {
                return content.trim();
            }
        } catch (Exception e) {
            log.warn("Culture EXPLAIN 失败: {}", e.getMessage());
        }
        return fallbackExplain(topic, identifyNote, knowledge, verification);
    }

    /**
     * 仅根据已入库传播边生成讲解；失败时退回边的原文列表。
     *
     * @param topic       规划主题
     * @param knowledge   格式化后的边
     * @param userMessage 用户原话
     * @return 讲解文本
     */
    private String explainGraph(String topic, String knowledge, String userMessage) {
        try {
            String prompt = """
                    你是文化关系讲解员。只用下列已入库传播边回答。
                    不得添加图中没有的传播关系，不得把推断写成已记录事实。
                    confidence 为 likely 或 disputed 时必须说出「可能」或「有争议」并带出处。
                    主题：%s
                    传播边：%s
                    用户原话：%s
                    """.formatted(blank(topic), blank(knowledge), blank(userMessage));
            LlmResponse resp = llmClient.call(prompt);
            String content = resp == null ? null : resp.content();
            if (content != null && !content.isBlank()) {
                return content.trim();
            }
        } catch (Exception e) {
            log.warn("Culture GRAPH EXPLAIN 失败: {}", e.getMessage());
        }
        return knowledge.isBlank() ? "图里还没有这条关系。" : knowledge;
    }

    /**
     * 把原始边格式化为注入 prompt 的条目列表。
     *
     * @param edges 已入库边
     * @return 多行文本
     */
    private static String formatEdges(List<CultureEdge> edges) {
        StringBuilder sb = new StringBuilder();
        for (CultureEdge edge : edges) {
            sb.append("- 从 ").append(edge.fromId())
                    .append(" 到 ").append(edge.toId())
                    .append("，传播：").append(edge.medium())
                    .append("，时间：").append(edge.timeLabel())
                    .append("，置信度：").append(edge.confidence())
                    .append("，出处：").append(edge.sourceTitle());
            if (edge.sourceUrl() != null && !edge.sourceUrl().isBlank()) {
                sb.append(" ").append(edge.sourceUrl());
            }
            if (edge.sourceCite() != null && !edge.sourceCite().isBlank()) {
                sb.append(" ").append(edge.sourceCite());
            }
            if (edge.note() != null && !edge.note().isBlank()) {
                sb.append("（").append(edge.note()).append("）");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String fallbackExplain(
            String topic, String identifyNote, String knowledge, SourceVerificationResult verification) {
        StringBuilder sb = new StringBuilder();
        if (!identifyNote.isBlank()) {
            sb.append(identifyNote).append("\n\n");
        }
        if (!topic.isBlank()) {
            sb.append("关于「").append(topic).append("」：\n");
        }
        if (!knowledge.isBlank()) {
            sb.append(knowledge);
        } else {
            sb.append("我这边暂时没有足够资料，你可以换个具体非遗名称再问我。");
        }
        if (verification != null) {
            sb.append("\n\n").append(formatVerification(verification));
        }
        return sb.toString();
    }

    private static String formatVerification(SourceVerificationResult verification) {
        if (verification == null) {
            return "### 可信度\n未核实。";
        }
        StringBuilder sb = new StringBuilder("### 相关依据\n");
        if (!verification.sources().isEmpty()) {
            verification.sources().forEach(source -> sb.append("- ")
                    .append(source.name())
                    .append(source.url().isBlank() ? "" : "：" + source.url())
                    .append("\n"));
        } else {
            sb.append("- 暂未找到可靠来源\n");
        }
        sb.append("\n### 可信度\n").append(switch (verification.status()) {
            case "LOCAL" -> "已使用本地非遗目录，未进行联网核验。";
            case "VERIFIED" -> "已通过公开来源核验。";
            case "PARTIAL" -> "已找到相关资料，但来源信息仍不完整。";
            default -> "暂未找到可靠依据，以上内容仅供参考。";
        });
        return sb.toString();
    }

    private String formatEntry(HeritageEntry e) {
        return """
                名称：%s
                门类：%s
                地域：%s
                历史：%s
                特点：%s
                工艺：%s
                文化意义：%s
                相关：%s
                现代发展：%s
                """.formatted(
                e.name(), e.category(), e.region(), e.history(), e.features(),
                e.process(), e.culture(), e.related(), e.modern());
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

    private static String blank(String v) {
        return v == null || v.isBlank() ? "（无）" : v;
    }

    private record IdentifyResult(String topic, String category, String note) {
    }
}
