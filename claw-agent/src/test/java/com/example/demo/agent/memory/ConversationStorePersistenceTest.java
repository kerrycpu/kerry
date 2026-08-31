package com.example.demo.agent.memory;

import com.example.demo.agent.memory.conversation.ConversationStore;
import com.example.demo.agent.memory.redis.RedisConversationRepository;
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
 * 持久化层为唯一读源：新建 Store 后仍能从 Redis 恢复。
 */
class ConversationStorePersistenceTest {

    private final List<String> backing = new ArrayList<>();
    private RedisConversationRepository repository;
    private ConversationStore store;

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
                redis, new ObjectMapper(), clock, Duration.ofHours(1), 100, false);
        store = new ConversationStore(clock, Duration.ofHours(1), 100, 100, 10, repository, null, 20);
    }

    @Test
    void buildHistory_loadsFromRedisAfterSimulatedRestart() {
        store.append("user", "问题1", "回答1");

        ConversationStore restarted = new ConversationStore(
                Clock.systemUTC(), Duration.ofHours(1), 100, 100, 10, repository, null, 20);

        String history = restarted.buildHistory("user");
        assertTrue(history.contains("问题1"));
        assertTrue(history.contains("回答1"));
    }

    @Test
    void buildHistory_readsRepositoryNotStaleMemory() {
        for (int i = 0; i < 15; i++) {
            store.append("user", "q-%02d".formatted(i), "a-%02d".formatted(i));
        }

        String history = store.buildHistory("user");
        assertFalse(history.contains("q-00"));
        assertFalse(history.contains("q-04"));
        assertTrue(history.contains("q-05"));
        assertTrue(history.contains("q-14"));
        assertEquals(10, countUserLines(history));
    }

    @Test
    void getLastAssistantReply_readsFromRepository() {
        store.append("user", "问题", "最新回答");

        assertEquals("最新回答", store.getLastAssistantReply("user"));

        ConversationStore fresh = new ConversationStore(
                Clock.systemUTC(), Duration.ofHours(1), 100, 100, 10, repository, null, 20);
        assertEquals("最新回答", fresh.getLastAssistantReply("user"));
    }

    private static int countUserLines(String history) {
        return (history.length() - history.replace("user:", "").length()) / "user:".length();
    }
}
