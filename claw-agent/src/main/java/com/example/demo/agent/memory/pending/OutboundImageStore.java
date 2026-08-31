package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 待发送图片字节暂存（生图/搜图异步 fallback），供 ChatHandler 取出发送。
 */
public final class OutboundImageStore {

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public OutboundImageStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    public void save(String userId, List<byte[]> images) {
        if (userId != null && images != null && !images.isEmpty()) {
            store.put(userId, new Entry(images, clock.millis()));
        }
    }

    public List<byte[]> take(String userId) {
        Entry entry = store.remove(userId);
        return entry == null ? null : entry.images();
    }

    public void cleanupExpired() {
        long now = clock.millis();
        store.entrySet().removeIf(e -> isExpired(e.getValue().createdAtMillis(), now));
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record Entry(List<byte[]> images, long createdAtMillis) {}
}
