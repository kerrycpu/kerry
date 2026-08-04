package com.example.demo.agent.skill.mcdonalds;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 麦当劳 Skill 会话存取。
 */
@Component
public class McDonaldsSessionStore {

    private final Map<String, McDonaldsSession> sessions = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    /**
     * @param clock 系统时钟
     * @param ttl   会话 TTL
     */
    public McDonaldsSessionStore(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * 读取会话。
     *
     * @param userId 用户 ID
     * @return 会话；不存在或过期时 empty
     */
    public Optional<McDonaldsSession> get(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        McDonaldsSession session = sessions.get(userId);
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
     * 保存会话。
     *
     * @param userId  用户 ID
     * @param session 会话
     */
    public void save(String userId, McDonaldsSession session) {
        if (userId != null && session != null) {
            sessions.put(userId, session);
        }
    }

    /**
     * 清除会话。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            sessions.remove(userId);
        }
    }

    /**
     * 当前毫秒时间戳。
     *
     * @return clock millis
     */
    public long now() {
        return clock.millis();
    }

    private boolean isExpired(long updatedAtMillis) {
        return clock.millis() - updatedAtMillis >= ttl.toMillis();
    }
}
