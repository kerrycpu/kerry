package com.example.demo.agent.memory;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryServiceSkillTurnTest {

    @Test
    void appendSkillTurn_storesTaggedExchange() {
        Clock clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        MemoryService memoryService = new MemoryService(clock, Duration.ofHours(2), 100);

        memoryService.appendSkillTurn("u1", "麦当劳", "1", "已选择门店：西湖店");

        String history = memoryService.buildHistory("u1");
        assertTrue(history.contains("[麦当劳] 1"));
        assertTrue(history.contains("[麦当劳] 已选择门店：西湖店"));
    }
}
