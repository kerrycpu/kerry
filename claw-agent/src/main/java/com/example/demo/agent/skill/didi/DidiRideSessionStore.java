package com.example.demo.agent.skill.didi;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 滴滴 Skill 会话存取，按 userId 隔离，TTL 与短期记忆一致。
 */
@Component
public class DidiRideSessionStore {

    private final Map<String, DidiRideSession> sessions = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    /**
     * @param clock 系统时钟
     * @param ttl   会话过期时长
     */
    public DidiRideSessionStore(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * 读取会话；过期则删除并返回 empty。
     *
     * @param userId 用户 ID
     * @return 会话；不存在或已过期时 empty
     */
    public Optional<DidiRideSession> get(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        DidiRideSession session = sessions.get(userId);
        if (session == null) {
            return Optional.empty();
        }
        if (isExpired(session.updatedAtMillis())) {
            sessions.remove(userId);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    /**
     * 保存或覆盖会话。
     *
     * @param userId  用户 ID
     * @param session 会话
     */
    public void save(String userId, DidiRideSession session) {
        if (userId != null && session != null) {
            sessions.put(userId, session);
        }
    }

    /**
     * 清除用户会话。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            sessions.remove(userId);
        }
    }

    /**
     * 清理全部过期会话。
     */
    public void removeExpired() {
        long now = clock.millis();
        sessions.entrySet().removeIf(e -> isExpired(e.getValue().updatedAtMillis(), now));
    }

    private boolean isExpired(long updatedAtMillis) {
        return isExpired(updatedAtMillis, clock.millis());
    }

    private boolean isExpired(long updatedAtMillis, long now) {
        return now - updatedAtMillis >= ttl.toMillis();
    }
}
