package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.memory.pending.VoiceReplyOptions;
import com.example.demo.service.speech.voice.UserVoicePreferenceStore;
import com.example.demo.service.speech.voice.VoiceCatalog;
import com.example.demo.service.speech.voice.VoicePreferenceResolver;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 统一 VoiceTool 测试。
 */
class VoiceToolTest {

    private MemoryService memoryService;
    private ContextMemory contextMemory;
    private VoicePreferenceService voicePreferenceService;
    private VoiceTool voiceTool;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        memoryService = new MemoryService(clock, Duration.ofHours(1), 100);
        contextMemory = new ContextMemory(clock, Duration.ofHours(1), 100);
        VoiceCatalog catalog = new VoiceCatalog("xiaoyao");
        UserVoicePreferenceStore store = new UserVoicePreferenceStore(clock, Duration.ofHours(1));
        VoicePreferenceResolver resolver = new VoicePreferenceResolver(catalog, store);
        voicePreferenceService = new VoicePreferenceService(catalog, store, resolver);
        voiceTool = new VoiceTool(memoryService, contextMemory, voicePreferenceService);
    }

    @Test
    void alwaysExposedToLlm() {
        assertTrue(voiceTool.supports("你现在支持什么声音回复"));
        assertTrue(voiceTool.supports("北京天气怎么样"));
    }

    @Test
    void listReturnsFormattedVoices() {
        VoicePreferenceService mockService = mock(VoicePreferenceService.class);
        VoiceTool tool = new VoiceTool(memoryService, contextMemory, mockService);
        when(mockService.formatList("user-1")).thenReturn("语音回复可选音色：\nxiaomei");

        String list = tool.execute("user-1", "{\"action\":\"list\"}");

        assertEquals("语音回复可选音色：\nxiaomei", list);
    }

    @Test
    void reply_enablesTtsWithOptionalVoice() {
        String ack = voiceTool.execute("user", "{\"action\":\"reply\",\"profile\":\"童声\"}");
        assertTrue(ack.contains("已启用语音回复"));

        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions("user");
        assertNotNull(opts);
        assertTrue(opts.preferVoice());
        assertEquals("度丫丫", opts.voiceOverride().orElseThrow().displayName());
    }

    @Test
    void repeat_returnsLastReplyAndEnablesTts() {
        memoryService.append("user", "自我介绍", "你好，我是柯政");

        String text = voiceTool.execute("user", "{\"action\":\"repeat\",\"profile\":\"小宇\"}");
        assertEquals("你好，我是柯政", text);

        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions("user");
        assertNotNull(opts);
        assertTrue(opts.preferVoice());
        assertEquals("度小宇", opts.voiceOverride().orElseThrow().displayName());
    }

    @Test
    void repeat_emptyHistory_returnsHint() {
        assertEquals("暂无上一句可朗读的内容，请先提问。",
                voiceTool.execute("user", "{\"action\":\"repeat\"}"));
    }

    @Test
    void set_appliesPersistentVoice() {
        String result = voiceTool.execute("user", "{\"action\":\"set\",\"profile\":\"女声\"}");
        assertTrue(result.contains("度小美"));
    }
}
