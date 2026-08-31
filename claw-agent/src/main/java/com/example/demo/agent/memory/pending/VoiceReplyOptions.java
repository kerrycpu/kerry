package com.example.demo.agent.memory.pending;

import com.example.demo.service.speech.voice.VoiceProfile;

import java.util.Optional;

/**
 * 语音回复选项：ChatHandler 发送回复前读取，决定是否优先语音和临时音色。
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
