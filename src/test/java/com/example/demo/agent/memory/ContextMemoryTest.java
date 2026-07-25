package com.example.demo.agent.memory;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ContextMemory 会话记忆与待处理图片管理测试。
 */
class ContextMemoryTest {

    /**
     * buildHistory 仅包含最近 prompt-rounds 轮（默认 10）。
     */
    @Test
    void buildHistory_limitsPromptRounds() {
        ContextMemory memory = memory(Duration.ofHours(1), 100);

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

    /**
     * 多张待处理图片可并存并按 ID 取出。
     */
    @Test
    void multiplePendingImagesCoexistAndCanBeTakenById() {
        ContextMemory memory = memory(Duration.ofHours(1), 100);

        PendingImage first = memory.savePendingImage("user", "first");
        PendingImage second = memory.savePendingImage("user", "second");

        assertEquals(1, first.sequence());
        assertEquals(2, second.sequence());
        assertEquals(2, memory.countPendingImages("user"));
        assertEquals(first, memory.takePendingImage("user", first.id()));
        assertEquals(second, memory.takePendingImage("user", second.id()));
        assertTrue(memory.takeAllPendingImages("user").isEmpty());
    }

    /**
     * takeAllPendingImages 应返回全部待处理图片。
     */
    @Test
    void takeAllPendingImagesReturnsEverySavedImage() {
        ContextMemory memory = memory(Duration.ofHours(1), 100);
        memory.savePendingImage("user", "first");
        memory.savePendingImage("user", "second");

        List<PendingImage> all = memory.takeAllPendingImages("user");
        assertEquals(2, all.size());
        assertEquals("first", all.get(0).visualDesc());
        assertEquals("second", all.get(1).visualDesc());
        assertEquals(0, memory.countPendingImages("user"));
    }

    /**
     * 清理应移除过期会话与待处理图片。
     */
    @Test
    void cleanupRemovesExpiredConversationAndPendingImage() {
        MutableClock clock = new MutableClock();
        ContextMemory memory = new ContextMemory(clock, Duration.ofMinutes(5), 100);
        memory.append("user", "question", "answer");
        memory.savePendingImage("user", "description");

        clock.advance(Duration.ofMinutes(5));
        memory.cleanupExpired();

        assertEquals("", memory.buildHistory("user"));
        assertEquals(0, memory.countPendingImages("user"));
    }

    /**
     * 清理应移除过期会话、待处理图片与暂存语音。
     */
    @Test
    void cleanupRemovesExpiredPendingVoice() {
        MutableClock clock = new MutableClock();
        ContextMemory memory = new ContextMemory(clock, Duration.ofMinutes(5), 100);
        memory.savePendingVoice("user", new byte[]{1, 2, 3}, 0, 8000);
        memory.setVoiceReplyOptions("user", VoiceReplyOptions.voiceInput());

        clock.advance(Duration.ofMinutes(5));
        memory.cleanupExpired();

        assertNull(memory.getPendingVoice("user"));
        assertNull(memory.takeVoiceReplyOptions("user"));
    }

    /**
     * 达到容量上限时应驱逐最久未使用的会话。
     */
    @Test
    void evictsLeastRecentlyUsedConversationAtCapacity() {
        MutableClock clock = new MutableClock();
        ContextMemory memory = new ContextMemory(clock, Duration.ofHours(1), 2);
        memory.append("oldest", "q1", "a1");
        clock.advance(Duration.ofSeconds(1));
        memory.append("recent", "q2", "a2");
        clock.advance(Duration.ofSeconds(1));
        memory.append("new", "q3", "a3");

        assertEquals("", memory.buildHistory("oldest"));
        assertFalse(memory.buildHistory("recent").isBlank());
        assertFalse(memory.buildHistory("new").isBlank());
    }

    /**
     * 应返回最近一条助手回复。
     */
    @Test
    void getLastAssistantReply_returnsMostRecentAssistantMessage() {
        ContextMemory memory = memory(Duration.ofHours(1), 100);
        memory.append("user", "q1", "a1");
        memory.append("user", "q2", "a2");

        assertEquals("a2", memory.getLastAssistantReply("user"));
    }

    /**
     * 无历史时应返回空字符串。
     */
    @Test
    void getLastAssistantReply_emptyWhenNoHistory() {
        ContextMemory memory = memory(Duration.ofHours(1), 100);
        assertEquals("", memory.getLastAssistantReply("user"));
    }

    /**
     * 清理应移除过期暂存文件。
     */
    @Test
    void cleanupRemovesExpiredPendingFile() {
        MutableClock clock = new MutableClock();
        ContextMemory memory = new ContextMemory(clock, Duration.ofMinutes(5), 100);
        memory.savePendingFile("user", new byte[]{1, 2}, "a.txt");
        memory.saveOutboundFile("user", new byte[]{3}, "out.txt");

        clock.advance(Duration.ofMinutes(5));
        memory.cleanupExpired();

        assertFalse(memory.hasPendingFile("user"));
        assertNull(memory.takeOutboundFile("user"));
    }

    /**
     * 并发追加应保持数据一致。
     */
    @Test
    void concurrentAppendsRemainConsistent() throws InterruptedException {
        ContextMemory memory = memory(Duration.ofHours(1), 100);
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

    private ContextMemory memory(Duration ttl, int maxUsers) {
        return new ContextMemory(new MutableClock(), ttl, maxUsers);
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
