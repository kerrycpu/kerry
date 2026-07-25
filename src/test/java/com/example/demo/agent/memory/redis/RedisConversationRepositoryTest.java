package com.example.demo.agent.memory.redis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * RedisConversationRepository 单元测试（内存模拟 Redis LIST）。
 */
class RedisConversationRepositoryTest {

    private final List<String> backing = new ArrayList<>();
    private RedisConversationRepository repository;

    @BeforeEach
    void setUp() {
        backing.clear();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ListOperations<String, String> listOps = mock(ListOperations.class);
        when(redis.opsForList()).thenReturn(listOps);

        when(listOps.rightPush(anyString(), anyString())).thenAnswer(invocation -> {
            backing.add(invocation.getArgument(1));
            return (long) backing.size();
        });
        doAnswer(invocation -> {
            long start = invocation.getArgument(1);
            if (start < 0) {
                int keep = (int) -start;
                while (backing.size() > keep) {
                    backing.remove(0);
                }
            }
            return null;
        }).when(listOps).trim(anyString(), anyLong(), anyLong());
        when(listOps.range(anyString(), anyLong(), anyLong())).thenAnswer(invocation -> {
            long start = invocation.getArgument(1);
            long end = invocation.getArgument(2);
            if (backing.isEmpty()) {
                return List.of();
            }
            int size = backing.size();
            int from = start >= 0 ? (int) start : Math.max(0, size + (int) start);
            int to = end >= 0 ? (int) end : size + (int) end;
            from = Math.max(0, Math.min(from, size - 1));
            to = Math.max(from, Math.min(to, size - 1));
            return new ArrayList<>(backing.subList(from, to + 1));
        });
        when(redis.expire(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);

        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        repository = new RedisConversationRepository(
                redis, new ObjectMapper(), clock, Duration.ofHours(2), 100, false);
    }

    @Test
    void appendAndLoadRecent() {
        repository.append("user", "user", "你好");
        repository.append("user", "assistant", "你好！");

        var messages = repository.loadRecent("user", 5);
        assertEquals(2, messages.size());
        assertEquals("user", messages.getFirst().role());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("你好！", repository.getLastAssistantReply("user"));
    }

    @Test
    void trimsToStorageLimit() {
        for (int i = 0; i < 105; i++) {
            repository.append("user", "user", "q" + i);
            repository.append("user", "assistant", "a" + i);
        }
        assertEquals(200, backing.size());
        var messages = repository.loadRecent("user", 100);
        assertEquals(200, messages.size());
        assertEquals("q5", messages.getFirst().content());
    }
}
