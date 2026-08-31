package com.example.demo.agent.memory.conversation;

import com.example.demo.agent.llm.SummaryService;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话历史存储。
 *
 * <ul>
 *   <li>有 {@link ConversationRepository} 时：读写均以 Redis 持久化层为准，进程内不重复缓存对话</li>
 *   <li>无 Repository 时（单元测试）：进程内 HashMap，受 storage/prompt 轮次与 TTL 约束</li>
 * </ul>
 *
 * <p>存储上限 {@code storageRounds}（默认 100 轮）；喂给 LLM 的上限 {@code promptRounds}（默认 10 轮）。</p>
 */
public final class ConversationStore {

    private static final int DEFAULT_STORAGE_ROUNDS = 100;
    private static final int DEFAULT_PROMPT_ROUNDS = 10;
    /** 历史对话最高 token 估算值（中文约 1 字符 ≈ 1.5 token，取一半作为保守上限） */
    private static final int MAX_ESTIMATED_TOKENS = 8000;

    private final Map<String, Conversation> store = new HashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;
    private final int maxUsers;
    private final int storageRounds;
    private final int promptRounds;
    private final ConversationRepository repository;
    private final boolean repositoryBacked;
    private final SummaryService summaryService;
    private final int rollingThresholdRounds;

    public ConversationStore(
            Clock clock,
            Duration memoryTtl,
            int maxUsers,
            int storageRounds,
            int promptRounds,
            ConversationRepository repository,
            SummaryService summaryService,
            int rollingThresholdRounds) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
        this.maxUsers = maxUsers;
        this.storageRounds = Math.max(storageRounds, 1);
        this.promptRounds = Math.max(promptRounds, 1);
        this.repository = repository;
        this.repositoryBacked = repository != null;
        this.summaryService = summaryService;
        this.rollingThresholdRounds = Math.max(rollingThresholdRounds, 1);
    }

    /**
     * 测试用：不接入持久化和摘要，默认 storage=100、prompt=10。
     */
    public ConversationStore(Clock clock, Duration memoryTtl, int maxUsers) {
        this(clock, memoryTtl, maxUsers, DEFAULT_STORAGE_ROUNDS, DEFAULT_PROMPT_ROUNDS, null, null, 20);
    }

    public synchronized void append(String userId, String userMsg, String assistantMsg) {
        if (repositoryBacked) {
            repository.append(userId, "user", userMsg);
            repository.append(userId, "assistant", assistantMsg);
            tryTriggerSummary(userId);
            return;
        }

        long now = clock.millis();
        removeExpired(now);
        Conversation current = store.get(userId);
        if (current == null && store.size() >= maxUsers) {
            removeOldest();
        }
        List<Message> history = current == null ? new ArrayList<>()
                : new ArrayList<>(current.messages());
        history.add(new Message("user", userMsg));
        history.add(new Message("assistant", assistantMsg));
        trimHistory(history);
        store.put(userId, new Conversation(List.copyOf(history), now));
    }

    public synchronized String buildHistory(String userId) {
        List<Message> messages = repositoryBacked
                ? loadFromRepository(userId, promptRounds)
                : tailRounds(resolveMemoryMessages(userId), promptRounds);
        messages = trimByTokens(messages);
        if (messages.isEmpty()) {
            return "";
        }
        return formatHistory(messages);
    }

    public synchronized String getLastAssistantReply(String userId) {
        if (repositoryBacked) {
            return repository.getLastAssistantReply(userId);
        }
        Conversation conversation = activeConversation(userId);
        if (conversation == null) {
            return "";
        }
        for (int i = conversation.messages().size() - 1; i >= 0; i--) {
            Message msg = conversation.messages().get(i);
            if ("assistant".equals(msg.role())) {
                return msg.content();
            }
        }
        return "";
    }

    public synchronized String buildSummary(String userId) {
        if (repositoryBacked) {
            return repository.getSummary(userId);
        }
        return "";
    }

    public synchronized void clear(String userId) {
        if (repositoryBacked) {
            repository.clear(userId);
            return;
        }
        store.remove(userId);
    }

    public synchronized void cleanupExpired() {
        if (!repositoryBacked) {
            removeExpired(clock.millis());
        }
    }

    private void tryTriggerSummary(String userId) {
        if (summaryService == null) {
            return;
        }
        int totalRounds;
        try {
            totalRounds = repository.countMessages(userId) / 2;
        } catch (Exception ignored) {
            return;
        }
        if (totalRounds <= rollingThresholdRounds) {
            return;
        }

        // 取最早 5 轮（10 条消息）
        List<String> oldest = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String msg = repository.popOldestMessage(userId);
            if (msg == null) {
                break;
            }
            oldest.add(msg);
        }
        if (oldest.isEmpty()) {
            return;
        }

        String dialogue = formatDialogue(oldest);
        String oldSummary = repository.getSummary(userId);
        String newSummary;
        if (oldSummary != null && !oldSummary.isBlank()) {
            newSummary = summaryService.mergeSummary(oldSummary, dialogue);
        } else {
            newSummary = summaryService.summarizeDialogue(dialogue);
        }

        if (!newSummary.isBlank()) {
            repository.saveSummary(userId, newSummary);
        }
    }

    private String formatDialogue(List<String> rawMessages) {
        // rawMessages 是 JSON，简单拼接让 LLM 自己理解
        StringBuilder sb = new StringBuilder();
        for (String msg : rawMessages) {
            if (msg != null) {
                sb.append(msg).append("\n");
            }
        }
        return sb.toString();
    }

    private List<Message> loadFromRepository(String userId, int maxRounds) {
        return repository.loadRecent(userId, maxRounds).stream()
                .map(msg -> new Message(msg.role(), msg.content()))
                .toList();
    }

    private List<Message> resolveMemoryMessages(String userId) {
        Conversation conversation = activeConversation(userId);
        if (conversation == null || conversation.messages().isEmpty()) {
            return List.of();
        }
        return conversation.messages();
    }

    private static List<Message> tailRounds(List<Message> messages, int maxRounds) {
        int maxMessages = Math.max(maxRounds, 1) * 2;
        if (messages.size() <= maxMessages) {
            return messages;
        }
        return messages.subList(messages.size() - maxMessages, messages.size());
    }

    private static List<Message> trimByTokens(List<Message> messages) {
        if (messages.isEmpty()) {
            return messages;
        }
        List<Message> copy = new ArrayList<>(messages);
        while (estimateTokens(copy) > MAX_ESTIMATED_TOKENS && copy.size() >= 2) {
            copy.remove(0);
            copy.remove(0);
        }
        return copy;
    }

    private static String formatHistory(List<Message> messages) {
        StringBuilder sb = new StringBuilder("对话历史：\n");
        for (Message msg : messages) {
            sb.append(msg.role()).append(": ").append(msg.content()).append("\n");
        }
        return sb.toString();
    }

    private synchronized Conversation activeConversation(String userId) {
        Conversation conversation = store.get(userId);
        if (conversation == null) {
            return null;
        }
        long now = clock.millis();
        if (isExpired(conversation.lastAccessMillis(), now)) {
            store.remove(userId);
            return null;
        }
        store.put(userId, conversation.touch(now));
        return conversation;
    }

    private void removeExpired(long now) {
        store.entrySet().removeIf(entry -> isExpired(entry.getValue().lastAccessMillis(), now));
    }

    private void removeOldest() {
        store.entrySet().stream()
                .min(Comparator.comparingLong(entry -> entry.getValue().lastAccessMillis()))
                .map(Map.Entry::getKey)
                .ifPresent(store::remove);
    }

    private void trimHistory(List<Message> history) {
        int maxMessages = storageRounds * 2;
        while (history.size() > maxMessages) {
            history.remove(0);
            history.remove(0);
        }
        while (estimateTokens(history) > MAX_ESTIMATED_TOKENS && history.size() >= 2) {
            history.remove(0);
            history.remove(0);
        }
    }

    private static int estimateTokens(List<Message> history) {
        int total = 0;
        for (Message msg : history) {
            total += msg.content() != null ? msg.content().length() / 2 : 0;
        }
        return total;
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record Message(String role, String content) {}

    private record Conversation(List<Message> messages, long lastAccessMillis) {
        Conversation touch(long now) {
            return new Conversation(messages, now);
        }
    }
}
