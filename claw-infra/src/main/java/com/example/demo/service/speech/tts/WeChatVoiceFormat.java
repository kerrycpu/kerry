package com.example.demo.service.speech.tts;

/**
 * 微信 iLink 协议 {@code voice_item.encode_type} 取值常量。
 *
 * <p>发送语音/音频文件时需指定 encode_type，与 bytes 格式一致。</p>
 */
public final class WeChatVoiceFormat {

    /** PCM 原始音频 */
    public static final int PCM = 1;
    /** AMR 窄带语音 */
    public static final int AMR = 5;
    /** SILK 语音（微信常用） */
    public static final int SILK = 6;
    /** MP3 音频（TTS 回复使用） */
    public static final int MP3 = 7;

    private WeChatVoiceFormat() {}
}
