package com.example.demo.agent.memory;

import com.example.demo.agent.memory.h2.TraceStore;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话历史存储：内存热缓存 + H2 持久化（重启后可恢复）。
 */
final class ConversationStore {

    private static final int MAX_ROUNDS = 10;
    /** 历史对话最高 token 估算值（中文约 1 字符 ≈ 1.5 token，取一半作为保守上限） */
    private static final int MAX_ESTIMATED_TOKENS = 8000;

    private final Map<String, Conversation> store = new HashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;
    private final int maxUsers;
    private final TraceStore traceStore;

    ConversationStore(Clock clock, Duration memoryTtl, int maxUsers, TraceStore traceStore) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
        this.maxUsers = maxUsers;
        this.traceStore = traceStore;
    }

    /**
     * 测试用：无 H2 持久化。
     */
    ConversationStore(Clock clock, Duration memoryTtl, int maxUsers) {
        this(clock, memoryTtl, maxUsers, null);
    }

    synchronized void append(String userId, String userMsg, String assistantMsg) {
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

        if (traceStore != null) {
            traceStore.saveConversation(userId, "user", userMsg);
            traceStore.saveConversation(userId, "assistant", assistantMsg);
        }
    }

    synchronized String buildHistory(String userId) {
        List<Message> messages = resolveMessages(userId);
        if (messages.isEmpty()) {
            return "";
        }
        return formatHistory(messages);
    }

    synchronized String getLastAssistantReply(String userId) {
        Conversation conversation = activeConversation(userId);
        if (conversation != null) {
            for (int i = conversation.messages().size() - 1; i >= 0; i--) {
                Message msg = conversation.messages().get(i);
                if ("assistant".equals(msg.role())) {
                    return msg.content();
                }
            }
        }
        if (traceStore != null) {
            return traceStore.getLastAssistantReply(userId);
        }
        return "";
    }

    synchronized void cleanupExpired() {
        removeExpired(clock.millis());
    }

    private List<Message> resolveMessages(String userId) {
        Conversation conversation = activeConversation(userId);
        if (conversation != null && !conversation.messages().isEmpty()) {
            return conversation.messages();
        }
        if (traceStore == null) {
            return List.of();
        }
        return traceStore.loadRecentMessages(userId, MAX_ROUNDS).stream()
                .map(msg -> new Message(msg.role(), msg.content()))
                .toList();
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

    private static void trimHistory(List<Message> history) {
        int maxMessages = MAX_ROUNDS * 2;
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
