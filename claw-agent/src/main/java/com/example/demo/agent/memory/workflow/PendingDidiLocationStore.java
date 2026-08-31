package com.example.demo.agent.memory.workflow;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 滴滴上下车点确认前暂存：用户确认后再 estimate。
 */
public final class PendingDidiLocationStore {

    private final Map<String, Entry> pending = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public PendingDidiLocationStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 保存待确认上下车点。
     *
     * @param userId   用户 ID
     * @param location POI 与坐标
     */
    public void save(String userId, PendingDidiLocation location) {
        if (userId == null || location == null) {
            return;
        }
        pending.put(userId, new Entry(location, clock.millis()));
    }

    /**
     * 读取待确认上下车点。
     *
     * @param userId 用户 ID
     * @return 暂存；不存在或过期时 empty
     */
    public Optional<PendingDidiLocation> get(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        Entry entry = pending.get(userId);
        if (entry == null || isExpired(entry.createdAtMillis())) {
            pending.remove(userId);
            return Optional.empty();
        }
        return Optional.of(entry.location());
    }

    /**
     * 清除指定用户的待确认上下车点。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            pending.remove(userId);
        }
    }

    public void cleanupExpired() {
        long now = clock.millis();
        pending.entrySet().removeIf(e -> now - e.getValue().createdAtMillis() >= memoryTtl.toMillis());
    }

    private boolean isExpired(long createdAtMillis) {
        return clock.millis() - createdAtMillis >= memoryTtl.toMillis();
    }

    private record Entry(PendingDidiLocation location, long createdAtMillis) {
    }
}
