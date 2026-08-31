package com.example.demo.agent.memory.pending;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 原始语音字节暂存：供 {@code speech_recognition} Tool 读取后 ASR。
 */
public final class PendingVoiceStore {

    private final Map<String, PendingVoice> pendingVoice = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public PendingVoiceStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    public void savePendingVoice(String userId, byte[] voiceBytes, int encodeType, int sampleRate) {
        if (userId != null && voiceBytes != null) {
            pendingVoice.put(userId, new PendingVoice(voiceBytes, encodeType, sampleRate, clock.millis()));
        }
    }

    public PendingVoiceData getPendingVoice(String userId) {
        PendingVoice pending = pendingVoice.get(userId);
        if (pending == null) {
            return null;
        }
        return new PendingVoiceData(pending.bytes(), pending.encodeType(), pending.sampleRate());
    }

    public void clearPendingVoice(String userId) {
        pendingVoice.remove(userId);
    }

    public void cleanupExpired() {
        long now = clock.millis();
        pendingVoice.entrySet().removeIf(entry -> isExpired(entry.getValue().createdAtMillis(), now));
    }

    private boolean isExpired(long timestamp, long now) {
        return now - timestamp >= memoryTtl.toMillis();
    }

    private record PendingVoice(byte[] bytes, int encodeType, int sampleRate, long createdAtMillis) {}
}
