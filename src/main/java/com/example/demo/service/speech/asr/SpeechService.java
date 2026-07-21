package com.example.demo.service.speech.asr;

/**
 * 语音识别（ASR）接口：将用户语音二进制转为文字。
 *
 * <p>由 {@link BaiduSpeechService} 实现，供 {@code SpeechRecognitionTool} 调用。</p>
 */
public interface SpeechService {

    /**
     * 识别语音内容为文字。
     *
     * @param voiceBytes 语音文件二进制（SDK 从微信 CDN 下载）
     * @param encodeType 微信编码类型：0=AMR, 1=SILK, 2=PCM
     * @param sampleRate 采样率（Hz），微信语音通常为 8000
     * @return 识别出的文字；未配置、不支持格式或 API 失败时返回空字符串
     */
    String recognize(byte[] voiceBytes, int encodeType, int sampleRate);
}
