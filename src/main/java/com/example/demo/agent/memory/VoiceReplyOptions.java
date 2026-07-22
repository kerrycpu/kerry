package com.example.demo.agent.memory;

import com.example.demo.service.speech.voice.VoiceProfile;

import java.util.Optional;

/**
 * 本轮 LLM 回复完成后的 TTS 选项，由 voice_reply / voice_repeat 等 Tool 写入，
 * 由 {@link ContextMemory#takeVoiceReplyOptions(String)} 在 ChatHandler 发送前取出。
 *
 * @param preferVoice    是否优先以语音（MP3）回复
 * @param voiceOverride  临时指定音色；空表示使用用户默认音色
 */
/**
 * 语音回复选项：ChatHandler 发送回复前读取，决定是否优先语音和音色覆盖。
 */
public record VoiceReplyOptions(boolean preferVoice, Optional<VoiceProfile> voiceOverride) {

    /**
     * 创建启用 TTS 的选项，可指定临时音色。
     *
     * @param voiceOverride 临时音色；{@code null} 视为未指定
     * @return TTS 已启用的选项
     */
    public static VoiceReplyOptions enabled(Optional<VoiceProfile> voiceOverride) {
        return new VoiceReplyOptions(true, voiceOverride == null ? Optional.empty() : voiceOverride);
    }

    /**
     * 用户语音输入场景下的默认 TTS 选项（不覆盖用户持久音色）。
     *
     * @return 语音输入场景的 TTS 选项
     */
    public static VoiceReplyOptions voiceInput() {
        return new VoiceReplyOptions(true, Optional.empty());
    }
}
