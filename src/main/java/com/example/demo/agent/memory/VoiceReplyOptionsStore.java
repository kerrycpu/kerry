package com.example.demo.agent.memory;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本轮回复 TTS 标记暂存：由 voice Tool 写入，ChatHandler 发送前取出。
 */
final class VoiceReplyOptionsStore {

    private final Map<String, StoredOptions> pending = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    VoiceReplyOptionsStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    void set(String userId, VoiceReplyOptions options) {
        if (userId != null && options != null) {
            pending.put(userId, new StoredOptions(options, clock.millis()));
        }
    }

    VoiceReplyOptions take(String userId) {
        if (userId == null) {
            return null;
        }
        StoredOptions stored = pending.remove(userId);
        return stored == null ? null : stored.options();
    }

    void cleanupExpired() {
        long now = clock.millis();
        pending.entrySet().removeIf(entry -> isExpired(entry.getValue().createdAtMillis(), now));
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record StoredOptions(VoiceReplyOptions options, long createdAtMillis) {}
}
