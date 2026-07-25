package com.example.demo.agent.memory;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code file_write} Tool 生成的待发送文件暂存。
 *
 * <p>当前为内存实现；后续可替换为持久化 outbound 队列。</p>
 */
final class OutboundFileStore {

    private final Map<String, FileEntry> store = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    OutboundFileStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    void save(String userId, byte[] fileBytes, String fileName) {
        if (userId != null && fileBytes != null) {
            store.put(userId, new FileEntry(fileBytes, fileName, clock.millis()));
        }
    }

    ContextMemory.OutboundFile take(String userId) {
        FileEntry entry = store.remove(userId);
        return entry == null ? null : new ContextMemory.OutboundFile(entry.bytes(), entry.fileName());
    }

    void cleanupExpired() {
        long now = clock.millis();
        store.entrySet().removeIf(entry -> isExpired(entry.getValue().createdAtMillis(), now));
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record FileEntry(byte[] bytes, String fileName, long createdAtMillis) {}
}
