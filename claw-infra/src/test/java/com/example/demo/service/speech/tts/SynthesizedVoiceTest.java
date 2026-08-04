package com.example.demo.service.speech.tts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * SynthesizedVoice MP3 语音合成结果封装测试。
 */
class SynthesizedVoiceTest {

    /**
     * mp3 工厂方法应使用微信 MP3 格式。
     */
    @Test
    void mp3_usesWeChatMp3Format() {
        byte[] mp3 = new byte[] {
                (byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0x00,
                0x01, 0x02, 0x03, 0x04
        };
        SynthesizedVoice voice = SynthesizedVoice.mp3(mp3);

        assertEquals("reply.mp3", voice.fileName());
        assertEquals(WeChatVoiceFormat.MP3, voice.encodeType());
        assertNull(voice.bitsPerSample());
        assertEquals(1, voice.durationMs());
    }
}
