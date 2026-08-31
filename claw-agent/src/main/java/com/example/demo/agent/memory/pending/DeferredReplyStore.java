package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 异步图片 outbound 期间暂存 LLM 文字回复，待图片发送后再发出。
 */
public final class DeferredReplyStore {

    private final Map<String, Deque<Entry>> store = new HashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public DeferredReplyStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 暂存待发送的文字回复。
     *
     * @param userId        用户 ID
     * @param text          LLM 回复正文
     * @param preferVoice   是否优先 TTS
     * @param voiceOverride 临时音色覆盖
     */
    public synchronized void defer(String userId, DeferredReply reply) {
        if (userId != null && reply != null) {
            store.computeIfAbsent(userId, ignored -> new ArrayDeque<>())
                    .addLast(new Entry(reply, clock.millis()));
        }
    }

    /**
     * 取出并清除暂存的文字回复。
     *
     * @param userId 用户 ID
     * @return 暂存回复；无则 null
     */
    public synchronized DeferredReply take(String userId) {
        if (userId == null) {
            return null;
        }
        Deque<Entry> replies = store.get(userId);
        if (replies == null) {
            return null;
        }
        Entry entry = replies.pollFirst();
        if (replies.isEmpty()) {
            store.remove(userId);
        }
        return entry == null ? null : entry.reply();
    }

    public synchronized List<DeferredReply> takeAll(String userId) {
        if (userId == null) {
            return List.of();
        }
        Deque<Entry> replies = store.remove(userId);
        return replies == null ? List.of() : replies.stream().map(Entry::reply).toList();
    }

    public synchronized void cleanupExpired() {
        long now = clock.millis();
        store.entrySet().removeIf(entry -> {
            entry.getValue().removeIf(value -> now - value.createdAtMillis() >= memoryTtl.toMillis());
            return entry.getValue().isEmpty();
        });
    }

    private record Entry(DeferredReply reply, long createdAtMillis) {}
}
