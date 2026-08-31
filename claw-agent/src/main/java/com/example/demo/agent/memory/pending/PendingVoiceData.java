package com.example.demo.agent.memory.pending;

/**
 * 暂存语音及其编码参数，供 ASR Tool 读取。
 *
 * @param bytes      原始语音字节
 * @param encodeType 微信编码：0=AMR, 1=SILK, 2=PCM
 * @param sampleRate 采样率（Hz）
 */
public record PendingVoiceData(byte[] bytes, int encodeType, int sampleRate) {}
