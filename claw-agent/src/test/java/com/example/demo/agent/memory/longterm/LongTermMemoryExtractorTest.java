package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class LongTermMemoryExtractorTest {

    private MemoryService memoryService;
    private LlmClient llmClient;
    private LongTermMemoryExtractor extractor;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        memoryService = new MemoryService(clock, Duration.ofHours(1), 100);
        llmClient = mock(LlmClient.class);
        extractor = new LongTermMemoryExtractor(memoryService, llmClient, Executors.newSingleThreadExecutor());
    }

    @Test
    void extractAndRememberAsync_persistsParsedFacts() throws Exception {
        memoryService.append("user", "记住我不吃辣", "好的");
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("不吃辣\n喜欢日本料理"));

        extractor.extractAndRememberAsync("user", "记住我不吃辣");
        Thread.sleep(200);

        String recalled = memoryService.recall("user", "不吃辣");
        assertTrue(recalled.contains("不吃辣"));
        assertTrue(recalled.contains("喜欢日本料理"));
    }
}
