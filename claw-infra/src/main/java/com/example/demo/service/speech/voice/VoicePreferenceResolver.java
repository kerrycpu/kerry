package com.example.demo.service.speech.voice;

import com.example.demo.service.speech.tts.TtsOptions;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 解析用户最终应使用的 TTS 音色，并转换为合成参数。
 *
 * <p>优先级：本条消息临时覆盖 &gt; 用户持久偏好 &gt; 全局默认音色。</p>
 */
@Component
@RequiredArgsConstructor
public class VoicePreferenceResolver {

    private final VoiceCatalog catalog;
    private final UserVoicePreferenceStore preferenceStore;

    @Value("${baidu.tts.spd:5}") private int defaultSpeed;
    @Value("${baidu.tts.pit:5}") private int defaultPitch;
    @Value("${baidu.tts.vol:5}") private int defaultVolume;

    /**
     * 解析用户当前应使用的音色（无临时覆盖）。
     *
     * @param userId 微信用户 id
     * @return 最终 {@link VoiceProfile}
     */
    public VoiceProfile resolve(String userId) {
        return resolve(userId, Optional.empty());
    }

    /**
     * 解析用户当前应使用的音色，支持本条消息临时覆盖。
     *
     * @param userId            微信用户 id
     * @param temporaryOverride 临时指定音色，如 voice_reply Tool 传入的女声
     * @return 最终 {@link VoiceProfile}
     */
    public VoiceProfile resolve(String userId, Optional<VoiceProfile> temporaryOverride) {
        if (temporaryOverride.isPresent()) return temporaryOverride.get();
        return preferenceStore.getProfileId(userId)
                .flatMap(catalog::findById)
                .orElseGet(catalog::defaultProfile);
    }

    /**
     * 将解析结果转为百度 TTS 请求参数。
     *
     * @param userId            微信用户 id
     * @param temporaryOverride 临时音色覆盖，无则 empty
     * @return 含 per/spd/pit/vol 的 {@link TtsOptions}
     */
    public TtsOptions toTtsOptions(String userId, Optional<VoiceProfile> temporaryOverride) {
        VoiceProfile profile = resolve(userId, temporaryOverride);
        return TtsOptions.of(profile, defaultSpeed, defaultPitch, defaultVolume);
    }
}
