package com.example.demo.agent.memory.redis;

import com.example.demo.agent.memory.conversation.ConversationMessage;
import com.example.demo.agent.memory.conversation.ConversationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Redis 对话历史：LIST 存 JSON，LTRIM 保留最近 N 轮，TTL 滑动过期。
 */
@Slf4j
@Component
public class RedisConversationRepository implements ConversationRepository {

    private static final String KEY_PREFIX = "chat:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Duration ttl;
    private final int maxStorageMessages;

    /**
     * @param redis              Redis 模板
     * @param objectMapper       JSON 序列化
     * @param clock              系统时钟
     * @param ttl                会话过期时长
     * @param storageRounds      最多保留对话轮数（每轮 user+assistant 两条）
     */
    @Autowired
    public RedisConversationRepository(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl,
            @Value("${agent.memory.storage-rounds:100}") int storageRounds) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.ttl = ttl;
        this.maxStorageMessages = Math.max(storageRounds, 1) * 2;
    }

    /** 测试用：指定存储上限。 */
    public RedisConversationRepository(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            Clock clock,
            Duration ttl,
            int storageRounds,
            boolean unused) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.ttl = ttl;
        this.maxStorageMessages = Math.max(storageRounds, 1) * 2;
    }

    @Override
    public void append(String userId, String role, String content) {
        String key = key(userId);
        try {
            String json = objectMapper.writeValueAsString(
                    new StoredMessage(role, content, clock.millis()));
            redis.opsForList().rightPush(key, json);
            redis.opsForList().trim(key, -maxStorageMessages, -1);
            redis.expire(key, ttl.toSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Redis 对话写入失败（不影响回复） userId={}: {}", userId, e.getMessage());
        }
    }

    @Override
    public List<ConversationMessage> loadRecent(String userId, int maxRounds) {
        try {
            String redisKey = key(userId);
            int limit = Math.max(maxRounds, 1) * 2;
            List<String> raw = redis.opsForList().range(redisKey, -limit, -1);
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            refreshTtl(redisKey);
            List<ConversationMessage> messages = new ArrayList<>(raw.size());
            for (String item : raw) {
                StoredMessage stored = parse(item);
                if (stored != null) {
                    messages.add(new ConversationMessage(stored.role(), stored.content()));
                }
            }
            return messages;
        } catch (Exception e) {
            log.warn("Redis conversation history unavailable, using empty history for userId={}: {}", userId, e.getMessage());
            return List.of();
        }
    }

    @Override
    public String getLastAssistantReply(String userId) {
        String redisKey = key(userId);
        List<String> raw = redis.opsForList().range(redisKey, -maxStorageMessages, -1);
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        refreshTtl(redisKey);
        for (int i = raw.size() - 1; i >= 0; i--) {
            StoredMessage stored = parse(raw.get(i));
            if (stored != null && "assistant".equals(stored.role())) {
                return stored.content();
            }
        }
        return "";
    }

    @Override
    public String getSummary(String userId) {
        String value = redis.opsForValue().get(summaryKey(userId));
        return value != null ? value : "";
    }

    @Override
    public void saveSummary(String userId, String summary) {
        String key = summaryKey(userId);
        redis.opsForValue().set(key, summary);
        redis.expire(key, ttl.toSeconds(), TimeUnit.SECONDS);
    }

    @Override
    public int countMessages(String userId) {
        Long size = redis.opsForList().size(key(userId));
        return size == null ? 0 : size.intValue();
    }

    @Override
    public void clear(String userId) {
        redis.delete(key(userId));
        redis.delete(summaryKey(userId));
    }

    @Override
    public String popOldestMessage(String userId) {
        return redis.opsForList().leftPop(key(userId));
    }

    private void refreshTtl(String redisKey) {
        redis.expire(redisKey, ttl.toSeconds(), TimeUnit.SECONDS);
    }

    private StoredMessage parse(String json) {
        try {
            return objectMapper.readValue(json, StoredMessage.class);
        } catch (Exception e) {
            log.warn("Redis 对话 JSON 解析失败: {}", e.getMessage());
            return null;
        }
    }

    private static String key(String userId) {
        return KEY_PREFIX + userId + ":msgs";
    }

    private static String summaryKey(String userId) {
        return KEY_PREFIX + userId + ":summary";
    }

    private record StoredMessage(String role, String content, long ts) {}
}
