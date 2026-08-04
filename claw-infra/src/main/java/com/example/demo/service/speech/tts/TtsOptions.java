package com.example.demo.service.speech.tts;

import com.example.demo.service.speech.voice.VoiceProfile;

/**
 * 单次 TTS 合成参数，对应百度 text2audio 请求字段。
 *
 * @param per    发音人 ID（百度 per 参数）
 * @param speed  语速 0–15，默认 5
 * @param pitch  音调 0–15，默认 5
 * @param volume 音量 0–15，默认 5
 */
public record TtsOptions(int per, int speed, int pitch, int volume) {

    /**
     * 从音色配置及全局默认值构建 TTS 参数。
     *
     * @param profile 用户选定的音色
     * @param speed   语速
     * @param pitch   音调
     * @param volume  音量
     * @return 可用于 {@link VoiceSynthesisService#synthesize} 的参数对象
     */
    public static TtsOptions of(VoiceProfile profile, int speed, int pitch, int volume) {
        return new TtsOptions(profile.baiduPer(), speed, pitch, volume);
    }
}
