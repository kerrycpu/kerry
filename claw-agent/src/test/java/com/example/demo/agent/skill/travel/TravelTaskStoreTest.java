package com.example.demo.agent.skill.travel;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TravelTaskStore 存取与过期测试。
 */
class TravelTaskStoreTest {

    private Clock clock;
    private TravelTaskStore store;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-08-03T07:00:00Z"), ZoneId.of("UTC"));
        store = new TravelTaskStore(clock, Duration.ofHours(2));
    }

    @Test
    void saveAndGet() {
        TravelTaskContext ctx = TravelTaskContext.empty(clock.millis())
                .withSlot("destination", "北京", clock.millis())
                .withSlot("capabilities", "ticket", clock.millis());
        store.save("u1", ctx);

        TravelTaskContext loaded = store.get("u1").orElseThrow();
        assertEquals("北京", loaded.destination());
        assertEquals("ticket", loaded.capabilitiesCsv());
        assertTrue(store.hasActive("u1"));
    }

    @Test
    void clearRemoves() {
        store.save("u1", TravelTaskContext.empty(clock.millis()).withSlot("destination", "杭州", clock.millis()));
        store.clear("u1");
        assertTrue(store.get("u1").isEmpty());
    }
}
