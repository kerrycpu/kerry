package com.example.demo.agent.memory;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ContextMemory 媒体暂存测试。
 */
class ContextMemoryTest {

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

    @Test
    void cleanupRemovesExpiredPendingImage() {
        MutableClock clock = new MutableClock();
        ContextMemory memory = new ContextMemory(clock, Duration.ofMinutes(5), 100);
        memory.savePendingImage("user", "description");

        clock.advance(Duration.ofMinutes(5));
        memory.cleanupExpired();

        assertEquals(0, memory.countPendingImages("user"));
    }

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

    private ContextMemory memory(Duration ttl, int maxUsers) {
        return new ContextMemory(new MutableClock(), ttl, maxUsers);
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
