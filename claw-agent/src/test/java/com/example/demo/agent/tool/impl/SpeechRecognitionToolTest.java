package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.speech.asr.SpeechService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SpeechRecognitionTool 语音识别工具测试。
 */
class SpeechRecognitionToolTest {

    private ContextMemory contextMemory;
    private SpeechService speechService;
    private SpeechRecognitionTool tool;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        contextMemory = new ContextMemory(clock, Duration.ofHours(1), 100);
        speechService = mock(SpeechService.class);
        tool = new SpeechRecognitionTool(contextMemory, speechService);
    }

    /**
     * 无待处理语音时不应支持。
     */
    @Test
    void supports_falseWhenNoPendingVoice() {
        assertFalse(tool.supports("user", "自我介绍"));
    }

    /**
     * 有待处理语音时应支持。
     */
    @Test
    void supports_trueWhenPendingVoiceExists() {
        contextMemory.savePendingVoice("user", new byte[]{1, 2, 3}, 0, 8000);
        assertTrue(tool.supports("user", "任意文字"));
    }

    /**
     * 执行时应使用会话用户 ID 而非 LLM 输入。
     */
    @Test
    void execute_usesSessionUserIdEvenIfLlmInputIsWrong() {
        contextMemory.savePendingVoice("user", new byte[]{1, 2, 3}, 0, 8000);
        when(speechService.recognize(any(), anyInt(), anyInt())).thenReturn("你好");

        String result = tool.execute("user", "自我介绍");

        assertEquals("你好", result);
        assertNull(contextMemory.getPendingVoice("user"));
    }
}
