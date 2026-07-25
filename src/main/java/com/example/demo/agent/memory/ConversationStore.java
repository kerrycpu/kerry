package com.example.demo.agent.memory;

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
 *   <li>有 {@link ConversationRepository} 时：读写均以持久化层为准（Redis/H2），进程内不重复缓存对话</li>
 *   <li>无 Repository 时（单元测试）：进程内 HashMap，受 storage/prompt 轮次与 TTL 约束</li>
 * </ul>
 *
 * <p>存储上限 {@code storageRounds}（默认 100 轮）；喂给 LLM 的上限 {@code promptRounds}（默认 10 轮）。</p>
 */
final class ConversationStore {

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

    ConversationStore(
            Clock clock,
            Duration memoryTtl,
            int maxUsers,
            int storageRounds,
            int promptRounds,
            ConversationRepository repository) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
        this.maxUsers = maxUsers;
        this.storageRounds = Math.max(storageRounds, 1);
        this.promptRounds = Math.max(promptRounds, 1);
        this.repository = repository;
        this.repositoryBacked = repository != null;
    }

    /**
     * 测试用：不接入持久化，默认 storage=100、prompt=10。
     */
    ConversationStore(Clock clock, Duration memoryTtl, int maxUsers) {
        this(clock, memoryTtl, maxUsers, DEFAULT_STORAGE_ROUNDS, DEFAULT_PROMPT_ROUNDS, null);
    }

    synchronized void append(String userId, String userMsg, String assistantMsg) {
        if (repositoryBacked) {
            repository.append(userId, "user", userMsg);
            repository.append(userId, "assistant", assistantMsg);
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

    synchronized String buildHistory(String userId) {
        List<Message> messages = repositoryBacked
                ? loadFromRepository(userId, promptRounds)
                : tailRounds(resolveMemoryMessages(userId), promptRounds);
        messages = trimByTokens(messages);
        if (messages.isEmpty()) {
            return "";
        }
        return formatHistory(messages);
    }

    synchronized String getLastAssistantReply(String userId) {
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

    synchronized void cleanupExpired() {
        if (!repositoryBacked) {
            removeExpired(clock.millis());
        }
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
