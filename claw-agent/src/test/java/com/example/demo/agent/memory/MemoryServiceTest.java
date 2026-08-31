package com.example.demo.agent.memory;

import com.example.demo.agent.llm.SummaryService;
import com.example.demo.agent.memory.conversation.ConversationRepository;
import com.example.demo.agent.memory.longterm.EmbeddingService;
import com.example.demo.agent.memory.longterm.LongTermMemoryRepository;
import com.example.demo.agent.memory.rag.KnowledgeBaseService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * MemoryService 对话短期记忆测试。
 */
class MemoryServiceTest {

    @Test
    void buildHistory_limitsPromptRounds() {
        MemoryService memory = memory(Duration.ofHours(1), 100);

        for (int i = 0; i < 12; i++) {
            memory.append("user", "question-%02d".formatted(i), "answer-%02d".formatted(i));
        }

        String history = memory.buildHistory("user");
        assertFalse(history.contains("question-00"));
        assertFalse(history.contains("question-01"));
        assertTrue(history.contains("question-02"));
        assertTrue(history.contains("question-11"));
        assertEquals(10, countOccurrences(history, "user:"));
    }

    @Test
    void cleanupRemovesExpiredConversation() {
        MutableClock clock = new MutableClock();
        MemoryService memory = new MemoryService(clock, Duration.ofMinutes(5), 100);
        memory.append("user", "question", "answer");

        clock.advance(Duration.ofMinutes(5));
        memory.cleanupExpired();

        assertEquals("", memory.buildHistory("user"));
    }

    @Test
    void evictsLeastRecentlyUsedConversationAtCapacity() {
        MutableClock clock = new MutableClock();
        MemoryService memory = new MemoryService(clock, Duration.ofHours(1), 2);
        memory.append("oldest", "q1", "a1");
        clock.advance(Duration.ofSeconds(1));
        memory.append("recent", "q2", "a2");
        clock.advance(Duration.ofSeconds(1));
        memory.append("new", "q3", "a3");

        assertEquals("", memory.buildHistory("oldest"));
        assertFalse(memory.buildHistory("recent").isBlank());
        assertFalse(memory.buildHistory("new").isBlank());
    }

    @Test
    void getLastAssistantReply_returnsMostRecentAssistantMessage() {
        MemoryService memory = memory(Duration.ofHours(1), 100);
        memory.append("user", "q1", "a1");
        memory.append("user", "q2", "a2");

        assertEquals("a2", memory.getLastAssistantReply("user"));
    }

    @Test
    void getLastAssistantReply_emptyWhenNoHistory() {
        MemoryService memory = memory(Duration.ofHours(1), 100);
        assertEquals("", memory.getLastAssistantReply("user"));
    }

    @Test
    void concurrentAppendsRemainConsistent() throws InterruptedException {
        MemoryService memory = memory(Duration.ofHours(1), 100);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        for (int i = 0; i < 100; i++) {
            int index = i;
            executor.submit(() -> memory.append("user", "q-" + index, "a-" + index));
        }
        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

        String history = memory.buildHistory("user");
        assertEquals(10, countOccurrences(history, "user:"));
        assertEquals(10, countOccurrences(history, "assistant:"));
    }

    @Test
    void recall_returnsStoredFacts() {
        MemoryService memory = memory(Duration.ofHours(1), 100);
        memory.remember("user", "喜欢日本料理");
        memory.remember("user", "不吃辣");

        String recalled = memory.recall("user", "今晚吃什么");
        assertTrue(recalled.contains("喜欢日本料理"));
        assertTrue(recalled.contains("不吃辣"));
    }

    @Test
    void buildLongTermContext_formatsPreferences() {
        MemoryService memory = memory(Duration.ofHours(1), 100);
        memory.remember("user", "喜欢日本料理");

        String context = memory.buildLongTermContext("user", "推荐餐厅");
        assertEquals("用户偏好：喜欢日本料理", context);
    }

    @Test
    void ingestTextsDelegatesToKnowledgeBaseService() {
        KnowledgeBaseService knowledgeBaseService = mock(KnowledgeBaseService.class);
        MemoryService memory = new MemoryService(
                new MutableClock(),
                Duration.ofHours(1),
                100,
                10,
                10,
                mock(ConversationRepository.class),
                mock(LongTermMemoryRepository.class),
                EmbeddingService.forTests(64),
                mock(SummaryService.class),
                null,
                knowledgeBaseService,
                5,
                20,
                true);

        memory.ingestTexts("doc-id", "doc-name", java.util.List.of("text"), null);

        verify(knowledgeBaseService).ingestTexts("doc-id", "doc-name", java.util.List.of("text"), null);
    }

    private MemoryService memory(Duration ttl, int maxUsers) {
        return new MemoryService(new MutableClock(), ttl, maxUsers);
    }

    private int countOccurrences(String text, String target) {
        return (text.length() - text.replace(target, "").length()) / target.length();
    }

    private static final class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
