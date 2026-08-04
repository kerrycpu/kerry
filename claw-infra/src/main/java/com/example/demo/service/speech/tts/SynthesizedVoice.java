package com.example.demo.service.speech.tts;

/**
 * TTS 合成结果：音频二进制及发送所需的元信息。
 *
 * @param bytes          音频文件内容（通常为 MP3）
 * @param fileName       发送文件时使用的文件名
 * @param encodeType     微信 iLink encode_type，见 {@link WeChatVoiceFormat}
 * @param sampleRate     采样率（Hz）
 * @param bitsPerSample  位深，MP3 可为 null
 * @param durationMs     估算播放时长（毫秒）
 */
public record SynthesizedVoice(
        byte[] bytes,
        String fileName,
        int encodeType,
        int sampleRate,
        Integer bitsPerSample,
        int durationMs) {

    /**
     * 从 MP3 字节构建合成结果，自动填充微信 MP3 格式元信息。
     *
     * @param mp3Bytes 百度 TTS 返回的 MP3 二进制
     * @return 可直接用于 sendFile 的 {@link SynthesizedVoice}
     */
    public static SynthesizedVoice mp3(byte[] mp3Bytes) {
        return new SynthesizedVoice(
                mp3Bytes, "reply.mp3", WeChatVoiceFormat.MP3,
                8000, null, Mp3AudioUtils.estimateDurationMs(mp3Bytes));
    }
}
