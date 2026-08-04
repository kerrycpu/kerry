package com.example.demo.service.speech.tts;

import java.util.Optional;

/**
 * 语音合成（TTS）接口：将文字转为可发送的音频。
 *
 * <p>由 {@link BaiduVoiceSynthesisService} 实现，供 {@link com.example.demo.service.reply.ReplyService} 调用。</p>
 */
public interface VoiceSynthesisService {

    /**
     * 将文字合成为音频。
     *
     * @param text    待朗读的文字，为空时直接返回 empty
     * @param options 发音人、语速、音调、音量等 TTS 参数
     * @return 合成成功时包含 MP3 及元信息；未配置或 API 失败时返回 {@link Optional#empty()}
     */
    Optional<SynthesizedVoice> synthesize(String text, TtsOptions options);
}
