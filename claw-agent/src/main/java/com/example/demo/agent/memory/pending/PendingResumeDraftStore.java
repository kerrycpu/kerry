package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 上一版一页简历结构化 JSON 暂存，供短指令修订时作为底稿。
 *
 * <p>生成成功后写入；上传新文件或粘贴完整正文时由 Workflow 覆盖。
 * 过期后按会话 TTL 清理，避免改技能时还要重新发 PDF。</p>
 */
public final class PendingResumeDraftStore {

    private final Map<String, Entry> drafts = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    /**
     * @param clock     用于过期判断
     * @param memoryTtl 草稿存活时长
     */
    public PendingResumeDraftStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 保存该用户上一版简历 JSON，覆盖旧值。
     *
     * @param userId 用户 ID
     * @param json   {@code ResumeContent} JSON
     */
    public void save(String userId, String json) {
        if (userId == null || userId.isBlank() || json == null || json.isBlank()) {
            return;
        }
        drafts.put(userId, new Entry(json, clock.millis()));
    }

    /**
     * 读取未过期的简历草稿 JSON。
     *
     * @param userId 用户 ID
     * @return 草稿；不存在或已过期时 empty
     */
    public Optional<String> get(String userId) {
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        Entry entry = drafts.get(userId);
        if (entry == null || isExpired(entry.createdAtMillis())) {
            drafts.remove(userId);
            return Optional.empty();
        }
        return Optional.of(entry.json());
    }

    /**
     * 是否有未过期草稿。
     *
     * @param userId 用户 ID
     * @return 有草稿时 true
     */
    public boolean has(String userId) {
        return get(userId).isPresent();
    }

    /**
     * 清除指定用户的简历草稿。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            drafts.remove(userId);
        }
    }

    /**
     * 清理过期草稿。
     */
    public void cleanupExpired() {
        long now = clock.millis();
        drafts.entrySet().removeIf(e -> now - e.getValue().createdAtMillis() >= memoryTtl.toMillis());
    }

    private boolean isExpired(long createdAtMillis) {
        return clock.millis() - createdAtMillis >= memoryTtl.toMillis();
    }

    private record Entry(String json, long createdAtMillis) {}
}
