package com.example.demo.service.speech.voice;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户 TTS 音色偏好存储（进程内内存，带 TTL）。
 *
 * <p>按 userId 保存 profileId；过期或未设置时由 {@link VoicePreferenceResolver} 回退默认音色。</p>
 */
@Component
public class UserVoicePreferenceStore {

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    /**
     * @param clock 用于判断 TTL 过期
     * @param ttl   偏好保留时长，默认与 {@code agent.memory.ttl} 一致
     */
    public UserVoicePreferenceStore(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * 保存用户选定的音色 id。
     *
     * @param userId    微信用户 id
     * @param profileId 音色 id，如 xiaomei
     */
    public void set(String userId, String profileId) {
        store.put(userId, new Entry(profileId, clock.millis()));
    }

    /**
     * 清除用户自定义音色，恢复使用系统默认。
     *
     * @param userId 微信用户 id
     */
    public void clear(String userId) {
        store.remove(userId);
    }

    /**
     * 读取用户保存的音色 id。
     *
     * @param userId 微信用户 id
     * @return 未过期时返回 profileId；未设置或已过期时 empty
     */
    public Optional<String> getProfileId(String userId) {
        Entry entry = store.get(userId);
        if (entry == null) return Optional.empty();
        if (isExpired(entry.updatedAtMillis())) {
            store.remove(userId);
            return Optional.empty();
        }
        return Optional.of(entry.profileId());
    }

    /** 判断条目是否已超过 TTL。 */
    private boolean isExpired(long updatedAtMillis) {
        return clock.millis() - updatedAtMillis >= ttl.toMillis();
    }

    /** 内存条目：profileId + 最后更新时间。 */
    private record Entry(String profileId, long updatedAtMillis) {}
}
