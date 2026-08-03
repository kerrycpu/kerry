package com.example.demo.agent.skill.travel;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Travel 任务上下文存取（按 userId，TTL 与短期记忆一致）。
 */
@Component
public class TravelTaskStore {

    private final Map<String, TravelTaskContext> tasks = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    /**
     * @param clock 时钟
     * @param ttl   过期时长
     */
    public TravelTaskStore(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * 读取进行中任务；过期则清除。
     *
     * @param userId 用户 ID
     * @return 任务；无或过期时 empty
     */
    public Optional<TravelTaskContext> get(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        TravelTaskContext ctx = tasks.get(userId);
        if (ctx == null) {
            return Optional.empty();
        }
        if (isExpired(ctx.updatedAtMillis())) {
            tasks.remove(userId);
            return Optional.empty();
        }
        return Optional.of(ctx);
    }

    /**
     * 保存任务上下文。
     *
     * @param userId 用户 ID
     * @param ctx    上下文
     */
    public void save(String userId, TravelTaskContext ctx) {
        if (userId != null && ctx != null) {
            tasks.put(userId, ctx.normalized(clock.millis()));
        }
    }

    /**
     * 清除任务。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            tasks.remove(userId);
        }
    }

    /**
     * @param userId 用户 ID
     * @return 是否有进行中任务
     */
    public boolean hasActive(String userId) {
        return get(userId).filter(TravelTaskContext::isActive).isPresent();
    }

    private boolean isExpired(long updatedAtMillis) {
        return clock.millis() - updatedAtMillis > ttl.toMillis();
    }
}
