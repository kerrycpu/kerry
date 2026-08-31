package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一页简历证件照暂存：与草稿同一 TTL，修订排版时不必重新发图。
 *
 * <p>不写入 {@code ResumeContent} JSON，避免把二进制塞进 LLM 上下文。</p>
 */
public final class PendingResumePhotoStore {

    /** 单张头像上限，与桌面聊天图片上限对齐。 */
    static final int MAX_PHOTO_BYTES = 10 * 1024 * 1024;

    private final Map<String, Entry> photos = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    /**
     * @param clock     用于过期判断
     * @param memoryTtl 头像存活时长
     */
    public PendingResumePhotoStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 保存该用户简历证件照，覆盖旧值。
     *
     * @param userId 用户 ID
     * @param bytes  图片原始字节
     */
    public void save(String userId, byte[] bytes) {
        if (userId == null || userId.isBlank() || bytes == null || bytes.length == 0) {
            return;
        }
        if (bytes.length > MAX_PHOTO_BYTES) {
            return;
        }
        photos.put(userId, new Entry(Arrays.copyOf(bytes, bytes.length), clock.millis()));
    }

    /**
     * 读取未过期的证件照。
     *
     * @param userId 用户 ID
     * @return 图片字节；不存在或已过期时 empty
     */
    public Optional<byte[]> get(String userId) {
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        Entry entry = photos.get(userId);
        if (entry == null || isExpired(entry.createdAtMillis())) {
            photos.remove(userId);
            return Optional.empty();
        }
        return Optional.of(Arrays.copyOf(entry.bytes(), entry.bytes().length));
    }

    /**
     * 是否有未过期证件照。
     *
     * @param userId 用户 ID
     * @return 有头像时 true
     */
    public boolean has(String userId) {
        return get(userId).isPresent();
    }

    /**
     * 清除指定用户的证件照。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            photos.remove(userId);
        }
    }

    /**
     * 清理过期证件照。
     */
    public void cleanupExpired() {
        long now = clock.millis();
        photos.entrySet().removeIf(e -> now - e.getValue().createdAtMillis() >= memoryTtl.toMillis());
    }

    private boolean isExpired(long createdAtMillis) {
        return clock.millis() - createdAtMillis >= memoryTtl.toMillis();
    }

    private record Entry(byte[] bytes, long createdAtMillis) {}
}
