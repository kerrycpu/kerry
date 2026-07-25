package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.service.speech.voice.VoiceCatalog;
import com.example.demo.service.speech.voice.VoicePreferenceResolver;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import com.example.demo.service.speech.voice.UserVoicePreferenceStore;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * VoiceHandler 语音/音色命令处理测试。
 */
class VoiceHandlerTest {

    private VoicePreferenceService voicePreferenceService;
    private VoiceHandler handler;
    private ILinkClient client;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        VoiceCatalog catalog = new VoiceCatalog("xiaoyao");
        UserVoicePreferenceStore store = new UserVoicePreferenceStore(clock, Duration.ofHours(1));
        VoicePreferenceResolver resolver = new VoicePreferenceResolver(catalog, store);
        voicePreferenceService = new VoicePreferenceService(catalog, store, resolver);
        handler = new VoiceHandler(voicePreferenceService);
        client = mock(ILinkClient.class);
    }

    /**
     * voice 命令应列出可选音色。
     */
    @Test
    void voiceCommand_listsProfiles() throws Exception {
        handler.handle(new AgentContext("user", "voice", client, null, null, 0, 8000, null, null, null));
        verify(client).sendText(eq("user"), contains("可选音色"));
    }

    /**
     * voice 命令应切换音色配置。
     */
    @Test
    void voiceCommand_switchesProfile() throws Exception {
        handler.handle(new AgentContext("user", "voice 女声", client, null, null, 0, 8000, null, null, null));
        verify(client).sendText(eq("user"), contains("度小美"));
    }

    /**
     * 中文「音色」命令应被匹配。
     */
    @Test
    void chineseCommand_matches() throws Exception {
        assertTrue(handler.matches("音色 童声"));
    }
}
