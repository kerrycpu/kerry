package com.example.demo.agent.tool.impl;

import java.util.Locale;
import java.util.Set;

/** 语音相关 Tool 的意图粗筛（最终是否调用由 LLM 决定）。 */
final class VoiceToolSupport {

    private static final Set<String> VOICE_TOPIC = Set.of(
            "音色", "声音", "声线", "发音人", "voice", "tts", "朗读",
            "童声", "女声", "男声", "语音");

    private static final Set<String> REPEAT_HINTS = Set.of(
            "再说", "再来", "重复", "读一遍", "念一遍", "朗读");

    private static final Set<String> SET_HINTS = Set.of(
            "以后", "今后", "默认", "切换", "换成", "改用", "改回");

    private VoiceToolSupport() {}

    static boolean hasVoiceTopic(String message) {
        if (message == null || message.isBlank()) return false;
        String normalized = message.toLowerCase(Locale.ROOT);
        return VOICE_TOPIC.stream().anyMatch(normalized::contains);
    }

    static boolean mayRepeat(String message) {
        if (!hasVoiceTopic(message)) return false;
        String normalized = message.toLowerCase(Locale.ROOT);
        return REPEAT_HINTS.stream().anyMatch(normalized::contains)
                || normalized.contains("语音回复")
                || normalized.contains("发语音");
    }

    static boolean mayEnableVoiceReply(String message) {
        return hasVoiceTopic(message);
    }

    static boolean mayListVoices(String message) {
        if (!hasVoiceTopic(message)) return false;
        String normalized = message.toLowerCase(Locale.ROOT);
        return normalized.contains("哪些") || normalized.contains("什么")
                || normalized.contains("有哪些") || normalized.contains("列出")
                || normalized.contains("支持") || normalized.contains("可选")
                || normalized.contains("列表") || normalized.contains("?")
                || normalized.contains("？");
    }

    static boolean maySetVoice(String message) {
        if (!hasVoiceTopic(message)) return false;
        String normalized = message.toLowerCase(Locale.ROOT);
        return SET_HINTS.stream().anyMatch(normalized::contains);
    }
}
