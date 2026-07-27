package com.example.demo.agent.memory;

import com.example.demo.agent.memory.longterm.EmbeddingService;
import com.example.demo.agent.memory.longterm.InMemoryLongTermMemoryRepository;
import com.example.demo.agent.memory.longterm.LongTermMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * 记忆门面：短期对话（Redis）+ 长期事实（PostgreSQL pgvector）。
 */
@Component
public class MemoryService {

    private final ConversationStore conversations;
    private final LongTermMemoryRepository longTermMemoryRepository;
    private final EmbeddingService embeddingService;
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
     * @param recallLimit              recall 最多返回条数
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
            @Value("${agent.memory.long-term.recall-limit:5}") int recallLimit,
            @Value("${agent.memory.long-term.enabled:false}") boolean longTermEnabled) {
        this.conversations = new ConversationStore(
                clock, memoryTtl, maxUsers, storageRounds, promptRounds, conversationRepository);
        this.longTermMemoryRepository = longTermMemoryRepository;
        this.embeddingService = embeddingService;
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
        embedding.ifPresent(vector -> longTermMemoryRepository.save(userId, fact.trim(), vector));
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
        List<String> facts = longTermMemoryRepository.searchSimilar(userId, embedding.get(), recallLimit);
        return facts.isEmpty() ? "" : String.join("、", facts);
    }

    /**
     * 构建写入 prompt 的长期记忆上下文块。
     *
     * @param userId 用户 ID
     * @param query  当前轮用户问题
     * @return 如「用户偏好：…」；无记忆时返回空字符串
     */
    public String buildLongTermContext(String userId, String query) {
        String recalled = recall(userId, query);
        if (recalled.isBlank()) {
            return "";
        }
        return "用户偏好：" + recalled;
    }

    /**
     * 定时清理过期的进程内短期对话缓存（Redis 模式为 no-op）。
     */
    @Scheduled(fixedDelayString = "${agent.memory.cleanup-interval:PT10M}")
    public void cleanupExpired() {
        conversations.cleanupExpired();
    }
}
