package com.example.demo.agent.memory.session;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * 工作记忆 Redis 存取，与短期记忆、长期记忆分离。
 *
 * <p>key: {@code task:{userId}:last}，TTL 同 {@code agent.memory.ttl}（默认 2h），
 * 新任务覆盖旧任务，对话结束自动过期。</p>
 */
@Slf4j
@Component
@ConditionalOnBean(StringRedisTemplate.class)
public class WorkMemoryStore {

    private static final String KEY_PREFIX = "task:";
    private static final String KEY_SUFFIX = ":last";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public WorkMemoryStore(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
    }

    /**
     * 保存工作记忆，覆盖已有。
     */
    public void save(String userId, WorkMemory memory) {
        try {
            String key = key(userId);
            String json = objectMapper.writeValueAsString(memory);
            redis.opsForValue().set(key, json);
            redis.expire(key, ttl.toSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.error("工作记忆写入失败 userId={}: {}", userId, e.getMessage());
        }
    }

    /**
     * 读取最近一次工作记忆。
     *
     * @return 记忆；无则 empty
     */
    public Optional<WorkMemory> load(String userId) {
        try {
            String json = redis.opsForValue().get(key(userId));
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, WorkMemory.class));
        } catch (Exception e) {
            log.warn("工作记忆读取失败 userId={}: {}", userId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 删除工作记忆（对话结束时或简单任务处理后）。
     */
    public void delete(String userId) {
        try {
            redis.delete(key(userId));
        } catch (Exception e) {
            log.warn("工作记忆删除失败 userId={}: {}", userId, e.getMessage());
        }
    }

    private static String key(String userId) {
        return KEY_PREFIX + userId + KEY_SUFFIX;
    }
}
