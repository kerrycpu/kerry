package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户上传文件的二进制暂存，供 {@code file_read} Tool 读取。
 *
 * <p>当前为内存实现；后续持久化时可替换为 DB/对象存储-backed Store，门面 API 保持不变。</p>
 */
public final class PendingFileStore {

    private final Map<String, PendingFile> pendingFiles = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public PendingFileStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    public void save(String userId, byte[] fileBytes, String fileName) {
        if (userId != null && fileBytes != null) {
            pendingFiles.put(userId, new PendingFile(fileBytes, fileName, clock.millis()));
        }
    }

    public byte[] getBytes(String userId) {
        PendingFile pf = pendingFiles.get(userId);
        return pf != null ? pf.bytes() : null;
    }

    public String getFileName(String userId) {
        PendingFile pf = pendingFiles.get(userId);
        return pf != null ? pf.fileName() : null;
    }

    public boolean has(String userId) {
        return pendingFiles.containsKey(userId);
    }

    public void clear(String userId) {
        pendingFiles.remove(userId);
    }

    public void cleanupExpired() {
        long now = clock.millis();
        pendingFiles.entrySet().removeIf(entry -> isExpired(entry.getValue().createdAtMillis(), now));
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record PendingFile(byte[] bytes, String fileName, long createdAtMillis) {}
}
