package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.VoiceReplyOptions;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VoiceReplyTool、VoiceRepeatTool、VoiceSetTool 语音回复相关工具测试。
 */
class VoiceReplyToolsTest {

    private ContextMemory contextMemory;
    private VoicePreferenceService voicePreferenceService;
    private VoiceReplyTool voiceReplyTool;
    private VoiceRepeatTool voiceRepeatTool;
    private VoiceSetTool voiceSetTool;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        contextMemory = new ContextMemory(clock, Duration.ofHours(1), 100);
        VoiceCatalog catalog = new VoiceCatalog("xiaoyao");
        UserVoicePreferenceStore store = new UserVoicePreferenceStore(clock, Duration.ofHours(1));
        VoicePreferenceResolver resolver = new VoicePreferenceResolver(catalog, store);
        voicePreferenceService = new VoicePreferenceService(catalog, store, resolver);
        voiceReplyTool = new VoiceReplyTool(contextMemory, voicePreferenceService);
        voiceRepeatTool = new VoiceRepeatTool(contextMemory, voicePreferenceService);
        voiceSetTool = new VoiceSetTool(voicePreferenceService);
    }

    /**
     * voice_reply 应启用 TTS 并可选指定音色。
     */
    @Test
    void voiceReply_enablesTtsWithOptionalVoice() {
        assertTrue(voiceReplyTool.supports("用童声做个自我介绍"));

        String ack = voiceReplyTool.execute("user", "童声");
        assertTrue(ack.contains("已启用语音回复"));

        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions("user");
        assertNotNull(opts);
        assertTrue(opts.preferVoice());
        assertEquals("度丫丫", opts.voiceOverride().orElseThrow().displayName());
    }

    /**
     * voice_repeat 应返回上一条回复并启用 TTS。
     */
    @Test
    void voiceRepeat_returnsLastReplyAndEnablesTts() {
        contextMemory.append("user", "自我介绍", "你好，我是柯政");
        assertTrue(voiceRepeatTool.supports("用男声再说一次"));

        String text = voiceRepeatTool.execute("user", "小宇");
        assertEquals("你好，我是柯政", text);

        VoiceReplyOptions opts = contextMemory.takeVoiceReplyOptions("user");
        assertNotNull(opts);
        assertTrue(opts.preferVoice());
        assertEquals("度小宇", opts.voiceOverride().orElseThrow().displayName());
    }

    /**
     * 无历史时 voice_repeat 应返回提示。
     */
    @Test
    void voiceRepeat_emptyHistory_returnsHint() {
        assertEquals("暂无上一句可朗读的内容，请先提问。", voiceRepeatTool.execute("user", ""));
    }

    /**
     * voice_set 应持久化设置默认音色。
     */
    @Test
    void voiceSet_appliesPersistentVoice() {
        assertTrue(voiceSetTool.supports("以后用女声回复"));

        String result = voiceSetTool.execute("user", "女声");
        assertTrue(result.contains("度小美"));
    }
}
