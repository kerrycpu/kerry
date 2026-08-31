package com.example.demo.agent.memory.pending;

import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 纯图片消息的视觉描述暂存：支持多张并存、按 ID 取出、TTL 过期。
 */
@Slf4j
public final class PendingImageStore {

    private final Map<String, List<PendingImage>> pendingImages = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public PendingImageStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    public PendingImage save(String userId, String visualDesc) {
        removeExpired(clock.millis());
        List<PendingImage> list = pendingImages.computeIfAbsent(userId, key -> new ArrayList<>());
        synchronized (list) {
            int sequence = list.size() + 1;
            PendingImage pending = new PendingImage(
                    UUID.randomUUID(), sequence, visualDesc, clock.millis());
            list.add(pending);
            log.info(">>> [暂存] {} | 图片{} | id={} | {}字",
                    userId, sequence, pending.id(), visualDesc.length());
            return pending;
        }
    }

    public int count(String userId) {
        List<PendingImage> list = pendingImages.get(userId);
        if (list == null) {
            return 0;
        }
        synchronized (list) {
            return list.size();
        }
    }

    public List<PendingImage> takeAll(String userId) {
        List<PendingImage> list = pendingImages.remove(userId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    public PendingImage takeById(String userId, UUID expectedId) {
        List<PendingImage> list = pendingImages.get(userId);
        if (list == null) {
            return null;
        }
        synchronized (list) {
            for (Iterator<PendingImage> it = list.iterator(); it.hasNext(); ) {
                PendingImage pending = it.next();
                if (pending.id().equals(expectedId)) {
                    it.remove();
                    if (list.isEmpty()) {
                        pendingImages.remove(userId, list);
                    }
                    return pending;
                }
            }
        }
        return null;
    }

    public void cleanupExpired() {
        removeExpired(clock.millis());
    }

    private void removeExpired(long now) {
        pendingImages.entrySet().removeIf(entry -> {
            List<PendingImage> list = entry.getValue();
            synchronized (list) {
                list.removeIf(pending -> isExpired(pending.createdAtMillis(), now));
                return list.isEmpty();
            }
        });
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }
}
