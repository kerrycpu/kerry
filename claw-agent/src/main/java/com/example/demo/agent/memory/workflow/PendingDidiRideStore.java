package com.example.demo.agent.memory.workflow;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 滴滴估价上下文暂存：用户确认车型下单时复用坐标，避免重复 geocode。
 */
public final class PendingDidiRideStore {

    private final Map<String, Entry> pending = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public PendingDidiRideStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 保存最近一次估价上下文，覆盖旧值。
     *
     * @param userId 用户 ID
     * @param ride   起终点与坐标
     */
    public void save(String userId, PendingDidiRide ride) {
        if (userId == null || ride == null) {
            return;
        }
        pending.put(userId, new Entry(ride, clock.millis()));
    }

    /**
     * 读取最近一次估价上下文。
     *
     * @param userId 用户 ID
     * @return 上下文；不存在或已过期时 empty
     */
    public Optional<PendingDidiRide> get(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        Entry entry = pending.get(userId);
        if (entry == null || isExpired(entry.createdAtMillis())) {
            pending.remove(userId);
            return Optional.empty();
        }
        return Optional.of(entry.ride());
    }

    /**
     * 清除指定用户的滴滴估价暂存。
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

    private record Entry(PendingDidiRide ride, long createdAtMillis) {}
}
