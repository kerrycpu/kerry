package com.example.demo.agent.skill.culture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CultureTaskStore 存取测试。
 */
class CultureTaskStoreTest {

    private Clock clock;
    private CultureTaskStore store;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-08-03T07:00:00Z"), ZoneId.of("UTC"));
        store = new CultureTaskStore(clock, Duration.ofHours(2));
    }

    @Test
    void saveAndGet() {
        CultureTaskContext ctx = CultureTaskContext.empty(clock.millis())
                .withSlot("topic", "苏绣", clock.millis());
        store.save("u1", ctx);

        CultureTaskContext loaded = store.get("u1").orElseThrow();
        assertEquals("苏绣", loaded.topic());
        assertTrue(store.hasActive("u1"));
    }

    @Test
    void clearRemoves() {
        store.save("u1", CultureTaskContext.empty(clock.millis()).withSlot("topic", "剪纸", clock.millis()));
        store.clear("u1");
        assertTrue(store.get("u1").isEmpty());
    }
}
