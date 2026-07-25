package com.example.demo.service.reply;

import com.example.demo.agent.AgentContext;
import com.example.demo.service.speech.tts.SynthesizedVoice;
import com.example.demo.service.speech.tts.TtsOptions;
import com.example.demo.service.speech.voice.VoicePreferenceResolver;
import com.example.demo.service.speech.voice.VoiceProfile;
import com.example.demo.service.speech.tts.VoiceSynthesisService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ReplyService 文字/语音回复发送逻辑测试。
 */
class ReplyServiceTest {

    private VoiceSynthesisService voiceSynthesisService;
    private VoicePreferenceResolver voicePreferenceResolver;
    private ReplyService replyService;
    private ILinkClient client;

    @BeforeEach
    void setUp() {
        voiceSynthesisService = mock(VoiceSynthesisService.class);
        voicePreferenceResolver = mock(VoicePreferenceResolver.class);
        replyService = new ReplyService(voiceSynthesisService, voicePreferenceResolver);
        ReflectionTestUtils.setField(replyService, "voiceReplyEnabled", true);
        ReflectionTestUtils.setField(replyService, "maxVoiceChars", 500);
        ReflectionTestUtils.setField(replyService, "textFallback", false);
        client = mock(ILinkClient.class);
        when(voicePreferenceResolver.toTtsOptions(anyString(), any()))
                .thenReturn(new TtsOptions(5003, 5, 5, 5));
    }

    /**
     * 短回复应仅发送 MP3 文件。
     */
    @Test
    void shortReply_sendsMp3FileOnly() throws Exception {
        byte[] audio = new byte[] {(byte) 0xFF, (byte) 0xFB, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05};
        SynthesizedVoice voice = SynthesizedVoice.mp3(audio);
        when(voiceSynthesisService.synthesize(eq("北京今天晴"), any(TtsOptions.class)))
                .thenReturn(Optional.of(voice));

        replyService.replyAfterVoiceInput(voiceContext("user"), "北京今天晴");

        verify(client).sendFile(eq("user"), same(audio), eq("reply.mp3"), eq("语音回复"));
        verify(client, never()).sendText(eq("user"), anyString());
    }

    /**
     * 启用文字兜底时应同时发送纯文本。
     */
    @Test
    void textFallbackEnabled_alsoSendsPlainText() throws Exception {
        ReflectionTestUtils.setField(replyService, "textFallback", true);
        byte[] audio = new byte[] {(byte) 0xFF, (byte) 0xFB, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05};
        when(voiceSynthesisService.synthesize(eq("你好"), any(TtsOptions.class)))
                .thenReturn(Optional.of(SynthesizedVoice.mp3(audio)));

        replyService.replyAfterVoiceInput(voiceContext("user"), "你好");

        verify(client).sendFile(eq("user"), same(audio), eq("reply.mp3"), eq("语音回复"));
        verify(client).sendText("user", "你好");
    }

    /**
     * 临时音色覆盖应传递给解析器。
     */
    @Test
    void temporaryVoiceOverride_usesResolverWithOverride() throws Exception {
        byte[] audio = new byte[] {(byte) 0xFF, (byte) 0xFB, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05};
        VoiceProfile female = new VoiceProfile("xiaomei", "度小美", "女声", 0);
        when(voiceSynthesisService.synthesize(eq("你好"), any(TtsOptions.class)))
                .thenReturn(Optional.of(SynthesizedVoice.mp3(audio)));

        replyService.replyPreferringVoice(
                voiceContext("user"), "你好", true, Optional.of(female));

        verify(voicePreferenceResolver).toTtsOptions("user", Optional.of(female));
    }

    /**
     * 超长回复应发送纯文本。
     */
    @Test
    void longReply_sendsText() throws Exception {
        String longReply = "a".repeat(501);

        replyService.replyAfterVoiceInput(voiceContext("user"), longReply);

        verify(voiceSynthesisService, never()).synthesize(anyString(), any());
        verify(client).sendText("user", longReply);
    }

    private AgentContext voiceContext(String userId) {
        return new AgentContext(userId, "[语音消息]", client, null, new byte[]{1, 2}, 0, 8000, null, null, null);
    }
}
