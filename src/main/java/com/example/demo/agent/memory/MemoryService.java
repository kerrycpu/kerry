package com.example.demo.agent.memory;

import com.example.demo.agent.llm.PromptBuilder;
import com.example.demo.agent.llm.SummaryService;
import com.example.demo.agent.memory.longterm.EmbeddingService;
import com.example.demo.agent.memory.longterm.InMemoryLongTermMemoryRepository;
import com.example.demo.agent.memory.longterm.LongTermMemoryRepository;
import com.example.demo.agent.memory.rag.KnowledgeBaseService;
import com.example.demo.agent.memory.rag.KnowledgeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 记忆门面：短期对话（Redis）+ 长期事实（PostgreSQL pgvector）。
 */
@Component
public class MemoryService {

    private final ConversationStore conversations;
    private final LongTermMemoryRepository longTermMemoryRepository;
    private final EmbeddingService embeddingService;
    private final WorkMemoryStore workMemoryStore;
    private final KnowledgeBaseService knowledgeBaseService;
    private final int recallLimit;
    private final boolean longTermEnabled;

    /**
     * @param clock                    系统时钟
     * @param memoryTtl                短期记忆 TTL
     * @param maxUsers                 进程内短期记忆最大用户数
     * @param storageRounds            短期存储轮数
     * @param promptRounds             喂给 LLM 的轮数
     * @param conversationRepository   短期记忆 Redis 仓库
     * @param longTermMemoryRepository 长期记忆仓库
     * @param embeddingService         向量化服务
     * @param summaryService           对话摘要服务
     * @param workMemoryStore          工作记忆存取（可选，测试环境可为 null）
     * @param recallLimit              recall 最多返回条数
     * @param rollingThresholdRounds   滚动摘要触发阈值
     * @param longTermEnabled          是否启用长期记忆
     */
    @Autowired
    public MemoryService(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration memoryTtl,
            @Value("${agent.memory.max-users:1000}") int maxUsers,
            @Value("${agent.memory.storage-rounds:100}") int storageRounds,
            @Value("${agent.memory.prompt-rounds:10}") int promptRounds,
            ConversationRepository conversationRepository,
            LongTermMemoryRepository longTermMemoryRepository,
            EmbeddingService embeddingService,
            SummaryService summaryService,
            @Autowired(required = false) WorkMemoryStore workMemoryStore,
            @Autowired(required = false) KnowledgeBaseService knowledgeBaseService,
            @Value("${agent.memory.long-term.recall-limit:5}") int recallLimit,
            @Value("${agent.memory.rolling-threshold-rounds:20}") int rollingThresholdRounds,
            @Value("${agent.memory.long-term.enabled:false}") boolean longTermEnabled) {
        this.conversations = new ConversationStore(
                clock, memoryTtl, maxUsers, storageRounds, promptRounds, conversationRepository,
                summaryService, rollingThresholdRounds);
        this.longTermMemoryRepository = longTermMemoryRepository;
        this.embeddingService = embeddingService;
        this.workMemoryStore = workMemoryStore;
        this.knowledgeBaseService = knowledgeBaseService;
        this.recallLimit = recallLimit;
        this.longTermEnabled = longTermEnabled;
    }

    /**
     * 单元测试用：不接入 Redis / PostgreSQL，长期记忆使用内存实现。
     */
    public MemoryService(Clock clock, Duration memoryTtl, int maxUsers) {
        this(clock, memoryTtl, maxUsers,
                new InMemoryLongTermMemoryRepository(),
                EmbeddingService.forTests(64));
    }

    MemoryService(
            Clock clock,
            Duration memoryTtl,
            int maxUsers,
            LongTermMemoryRepository longTermMemoryRepository,
            EmbeddingService embeddingService) {
        this.conversations = new ConversationStore(clock, memoryTtl, maxUsers);
        this.longTermMemoryRepository = longTermMemoryRepository;
        this.embeddingService = embeddingService;
        this.workMemoryStore = null;
        this.knowledgeBaseService = null;
        this.recallLimit = 5;
        this.longTermEnabled = true;
    }

    /**
     * 追加一轮 user/assistant 对话到短期记忆。
     */
    public void append(String userId, String userMsg, String assistantMsg) {
        conversations.append(userId, userMsg, assistantMsg);
    }

    /**
     * 构建格式化的短期对话历史，供 LLM prompt 使用。
     */
    public String buildHistory(String userId) {
        return conversations.buildHistory(userId);
    }

    /**
     * 取上一轮助手回复文字（用于 voice repeat 朗读）。
     */
    public String getLastAssistantReply(String userId) {
        return conversations.getLastAssistantReply(userId);
    }

    /**
     * 写入一条长期记忆事实（含向量化）。
     *
     * @param userId 用户 ID
     * @param fact   事实文本
     */
    public void remember(String userId, String fact) {
        if (!longTermEnabled || fact == null || fact.isBlank()) {
            return;
        }
        Optional<float[]> embedding = embeddingService.embed(fact.trim());
        embedding.ifPresent(vector -> longTermMemoryRepository.save(userId, fact.trim(), vector, "profile"));
    }

    /**
     * 按语义检索与用户问题相关的长期记忆事实。
     *
     * @param userId 用户 ID
     * @param query  当前用户问题或 prompt 内容
     * @return 相关事实，用顿号连接；无结果时返回空字符串
     */
    public String recall(String userId, String query) {
        if (!longTermEnabled || query == null || query.isBlank()) {
            return "";
        }
        Optional<float[]> embedding = embeddingService.embed(query);
        if (embedding.isEmpty()) {
            return "";
        }
        List<String> facts = longTermMemoryRepository.searchSimilarByType(
                userId, embedding.get(), recallLimit, "profile");
        return facts.isEmpty() ? "" : String.join("、", facts);
    }

    /**
     * @param userId 用户 ID
     * @return 滚动摘要文本；无摘要时返回空字符串
     */
    public String buildSummary(String userId) {
        return conversations.buildSummary(userId);
    }

    /**
     * 构建写入 prompt 的长期记忆上下文块。
     *
     * @param userId 用户 ID
     * @param query  当前轮用户问题
     * @return 如「用户偏好：…」；无记忆时返回空字符串
     */
    public String buildLongTermContext(String userId, String query) {
        StringBuilder sb = new StringBuilder();
        String recalled = recall(userId, query);
        if (!recalled.isBlank()) {
            sb.append("用户偏好：").append(recalled);
        }
        String workflowContext = buildWorkflowContext(userId, query, resolveWorkflowComplexity(userId));
        if (!workflowContext.isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("\n\n");
            }
            sb.append(workflowContext);
        }
        return sb.toString();
    }

    /**
     * 构建知识库上下文：语义检索与用户问题相关的文档片段。
     *
     * @param userId 用户 ID
     * @param query  当前轮用户问题
     * @return 格式化的知识库上下文；未启用或无结果时返回空字符串
     */
    public String buildKnowledgeContext(String userId, String query) {
        if (knowledgeBaseService == null) {
            return "";
        }
        String knowledge = knowledgeBaseService.retrieve(userId, query);
        if (knowledge.isBlank()) {
            return "";
        }
        return "[知识库参考]\n"
                + "以下是与用户问题相关的知识库内容，请参考这些内容回答问题：\n---\n"
                + knowledge
                + "\n---";
    }

    /**
     * 文档入库：将用户上传的文件解析、向量化并存入知识库。
     *
     * @param fileName  文件名
     * @param fileBytes 文件二进制
     * @param userId    上传用户（null = 全局知识库）
     * @return 成功入库的 chunk 数量
     */
    public int ingestDocument(String fileName, byte[] fileBytes, String userId) {
        if (knowledgeBaseService == null) {
            return 0;
        }
        return knowledgeBaseService.ingest(fileName, fileBytes, userId);
    }

    /**
     * 列出知识库所有已上传文档。
     *
     * @return 文档摘要列表
     */
    public List<KnowledgeRepository.DocInfo> listKnowledgeDocs() {
        if (knowledgeBaseService == null) {
            return List.of();
        }
        return knowledgeBaseService.listDocs();
    }

    /**
     * 删除知识库指定文档的所有分块。
     *
     * @param docId 文档 ID
     * @return 是否删除成功
     */
    public boolean deleteKnowledgeDoc(String docId) {
        if (knowledgeBaseService == null) {
            return false;
        }
        return knowledgeBaseService.delete(docId);
    }

    /**
     * 复杂任务执行前：检索相似工作流，供 LLM 参考。
     *
     * @param userId     用户 ID
     * @param query      当前用户问题
     * @param complexity 任务复杂度（仅 complex 时检索）
     * @return 相似工作流上下文；无结果或非 complex 时返回空字符串
     */
    public String buildWorkflowContext(String userId, String query, String complexity) {
        if (!longTermEnabled || !"complex".equals(complexity) || query == null || query.isBlank()) {
            return "";
        }
        Optional<float[]> embedding = embeddingService.embed(query);
        if (embedding.isEmpty()) {
            return "";
        }
        List<String> workflows = longTermMemoryRepository.searchSimilarByType(
                userId, embedding.get(), recallLimit, "workflow");
        if (workflows.isEmpty()) {
            return "";
        }
        return "相似工作流参考：" + String.join("；", workflows);
    }

    /**
     * 复杂任务完成后：将工作流同步到长期记忆。
     *
     * @param userId 用户 ID
     * @param fact   工作流描述文本
     */
    public void saveWorkflow(String userId, String fact) {
        if (!longTermEnabled || fact == null || fact.isBlank()) {
            return;
        }
        Optional<float[]> embedding = embeddingService.embed(fact.trim());
        embedding.ifPresent(vector -> longTermMemoryRepository.save(userId, fact.trim(), vector, "workflow"));
    }

    /**
     * 将工具执行结果格式化为可持久化的工作流描述。
     *
     * @param description 任务描述
     * @param toolResults 工具执行结果
     * @return 工作流文本
     */
    public String buildWorkflowFact(String description, List<PromptBuilder.ToolResult> toolResults) {
        if (toolResults == null || toolResults.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(description).append(": ");
        for (int i = 0; i < toolResults.size(); i++) {
            if (i > 0) {
                sb.append("→");
            }
            sb.append(circledNumber(i + 1)).append(readableToolLabel(toolResults.get(i).tool()));
        }
        return sb.toString();
    }

    /**
     * 构建写入 prompt 的上一轮工作记忆上下文。
     *
     * @param userId 用户 ID
     * @return 格式化任务摘要；无记忆时返回空字符串
     */
    public String buildLastTaskContext(String userId) {
        if (workMemoryStore == null) {
            return "";
        }
        return workMemoryStore.load(userId)
                .map(this::formatWorkMemoryContext)
                .orElse("");
    }

    /**
     * 将本轮工具执行结果记录为工作记忆。
     *
     * @param userId      用户 ID
     * @param description 任务描述（通常为用户原话）
     * @param toolResults 本轮调用的工具及结果
     */
    public void recordWorkMemory(
            String userId, String description, List<PromptBuilder.ToolResult> toolResults) {
        if (workMemoryStore == null || toolResults == null || toolResults.isEmpty()) {
            return;
        }
        List<WorkMemory.Step> steps = buildStepsFromToolResults(toolResults);
        String complexity = steps.size() >= 5 ? "complex" : "simple";
        WorkMemory wm = new WorkMemory(
                UUID.randomUUID().toString(),
                description,
                complexity,
                steps,
                null);
        workMemoryStore.save(userId, wm);
    }

    private List<WorkMemory.Step> buildStepsFromToolResults(List<PromptBuilder.ToolResult> toolResults) {
        List<WorkMemory.Step> steps = new ArrayList<>();
        for (int i = 0; i < toolResults.size(); i++) {
            PromptBuilder.ToolResult tr = toolResults.get(i);
            steps.add(new WorkMemory.Step(i + 1, tr.tool(), tr.tool(), tr.result(), "done"));
        }
        return steps;
    }

    private String resolveWorkflowComplexity(String userId) {
        if (workMemoryStore == null) {
            return "simple";
        }
        return workMemoryStore.load(userId)
                .map(WorkMemory::complexity)
                .orElse("simple");
    }

    private String formatWorkMemoryContext(WorkMemory wm) {
        StringBuilder sb = new StringBuilder();
        sb.append("上一轮任务：").append(wm.description());
        if (wm.steps() != null && !wm.steps().isEmpty()) {
            sb.append("（");
            for (int i = 0; i < wm.steps().size(); i++) {
                WorkMemory.Step step = wm.steps().get(i);
                if (i > 0) {
                    sb.append("→");
                }
                sb.append(circledNumber(step.step())).append(step.desc());
            }
            sb.append("）");
        }
        sb.append("\n已完成步骤：");
        String completed = wm.steps().stream()
                .filter(step -> "done".equals(step.status()))
                .map(step -> circledNumber(step.step()))
                .reduce((a, b) -> a + " " + b)
                .orElse("无");
        sb.append(completed);
        return sb.toString();
    }

    private static String readableToolLabel(String toolName) {
        return switch (toolName) {
            case "weather" -> "\u67e5\u5929\u6c14";
            case "web_search" -> "\u8054\u7f51\u641c";
            case "train_ticket" -> "\u8ba2\u706b\u8f66\u7968";
            case "amap" -> "\u5730\u56fe\u641c";
            case "kaiqiu" -> "\u4e52\u4e53\u7403";
            case "express_track" -> "\u67e5\u5feb\u9012";
            case "horoscope" -> "\u661f\u5ea7";
            case "image_gen" -> "AI\u751f\u56fe";
            case "image_search" -> "\u641c\u56fe\u7247";
            case "speech_recognition" -> "\u8bed\u97f3\u8bc6\u522b";
            case "file_read" -> "\u8bfb\u6587\u4ef6";
            case "file_write" -> "\u5199\u6587\u4ef6";
            case "voice" -> "\u8bed\u97f3\u5408\u6210";
            default -> toolName;
        };
    }

    private static String circledNumber(int step) {
        if (step >= 1 && step <= 20) {
            return String.valueOf((char) ('\u2460' + step - 1));
        }
        return String.valueOf(step);
    }

    /**
     * 定时清理过期的进程内短期对话缓存（Redis 模式为 no-op）。
     */
    @Scheduled(fixedDelayString = "${agent.memory.cleanup-interval:PT10M}")
    public void cleanupExpired() {
        conversations.cleanupExpired();
    }
}

