package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PromptBuilderTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-07-23T08:30:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void includesActualCurrentDateTime() {
        MemoryService memory = mock(MemoryService.class);
        when(memory.buildHistory("user")).thenReturn("");
        when(memory.buildLongTermContext("user", "今天有什么新闻")).thenReturn("");
        when(memory.buildKnowledgeContext("user", "今天有什么新闻")).thenReturn("");
        when(memory.buildLastTaskContext("user")).thenReturn("");
        when(memory.buildSummary("user")).thenReturn("");
        ContextMemory contextMemory = mock(ContextMemory.class);
        when(contextMemory.getPendingDidiRide("user")).thenReturn(java.util.Optional.empty());
        when(contextMemory.listDidiOrders("user")).thenReturn(java.util.List.of());
        PromptBuilder builder = new PromptBuilder(memory, contextMemory, FIXED_CLOCK);

        String prompt = builder.buildPrompt("user", "今天有什么新闻", "今天有什么新闻", List.of());

        assertTrue(prompt.contains("当前日期时间：2026年7月23日"));
        assertTrue(prompt.contains("搜索 query 必须基于上述当前日期"));
        assertTrue(prompt.contains("算命/占卜"));
        assertTrue(prompt.contains("情感倾诉"));
    }
}
