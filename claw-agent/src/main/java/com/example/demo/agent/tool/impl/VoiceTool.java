package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.memory.pending.VoiceReplyOptions;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import com.example.demo.service.speech.voice.VoiceProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 统一的音色与 TTS Tool：list / set / reply / repeat 通过 {@code action} 区分。
 */
@Component
@RequiredArgsConstructor
public class VoiceTool implements Tool {

    private final MemoryService memoryService;
    private final ContextMemory contextMemory;
    private final VoicePreferenceService voicePreferenceService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code voice}
     */
    @Override
    public String name() {
        return "voice";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用及 action 含义
     */
    @Override
    public String description() {
        return "音色与 TTS 语音回复。"
                + "action=list 列出音色；set 持久改默认音色(profile/reset)；"
                + "reply 为本轮新回答启用 TTS(profile 可选)；"
                + "repeat 朗读上一轮回复(profile 可选)。"
                + "调用 reply 后继续用自然语言回答，正文勿写舞台说明。";
    }

    /**
     * {@inheritDoc}
     *
     * @return OpenAI Function Calling 参数 schema
     */
    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of(
                                "type", "string",
                                "enum", List.of("list", "set", "reply", "repeat"),
                                "description", "list|set|reply|repeat"),
                        "profile", Map.of(
                                "type", "string",
                                "description", "音色名如女声/童声/男声；set 时可用 reset")),
                "required", List.of("action"));
    }

    /**
     * {@inheritDoc}
     *
     * @param input JSON 参数或兼容的 plain profile
     * @return 执行结果
     */
    @Override
    public String execute(String input) {
        return execute("", input);
    }

    /**
     * 按 action 执行音色相关操作。
     *
     * @param userId 当前用户 ID
     * @param input  JSON 参数，如 {@code {"action":"reply","profile":"童声"}}
     * @return 操作结果或上一轮回复（repeat）
     */
    @Override
    public String execute(String userId, String input) {
        VoiceRequest request = parse(input);
        return switch (request.action()) {
            case "list" -> voicePreferenceService.formatList(userId);
            case "set" -> handleSet(userId, request.profile());
            case "reply" -> handleReply(userId, request.profile());
            case "repeat" -> handleRepeat(userId, request.profile());
            default -> "未知 action: " + request.action();
        };
    }

    private String handleSet(String userId, String profile) {
        if (profile == null || profile.isBlank()) {
            return voicePreferenceService.formatList(userId);
        }
        String keyword = profile.trim();
        if (isReset(keyword)) {
            voicePreferenceService.reset(userId);
            return "已恢复默认音色：" + voicePreferenceService.currentProfile(userId).describe();
        }
        Optional<VoiceProfile> voice = voicePreferenceService.findProfile(keyword);
        if (voice.isEmpty()) {
            return voicePreferenceService.unknownHint();
        }
        voicePreferenceService.applyPersistent(userId, voice.get());
        return voicePreferenceService.confirmPersistent(voice.get());
    }

    private String handleReply(String userId, String profile) {
        Optional<VoiceProfile> voice = voicePreferenceService.findProfile(profile);
        if (voice.isEmpty() && profile != null && !profile.isBlank()) {
            return voicePreferenceService.unknownHint();
        }
        contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.enabled(voice));
        return voice.map(v -> "已启用语音回复，音色：" + v.describe())
                .orElse("已启用语音回复，将使用当前默认音色");
    }

    private String handleRepeat(String userId, String profile) {
        String lastReply = memoryService.getLastAssistantReply(userId);
        if (lastReply.isBlank()) {
            return "暂无上一句可朗读的内容，请先提问。";
        }
        Optional<VoiceProfile> voice = voicePreferenceService.findProfile(profile);
        if (voice.isEmpty() && profile != null && !profile.isBlank()) {
            return voicePreferenceService.unknownHint();
        }
        contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.enabled(voice));
        return lastReply;
    }

    private VoiceRequest parse(String input) {
        if (input == null || input.isBlank()) {
            return new VoiceRequest("list", "");
        }
        String trimmed = input.trim();
        if (trimmed.startsWith("{")) {
            return new VoiceRequest(
                    ToolJson.field(trimmed, "action", "reply"),
                    ToolJson.field(trimmed, "profile", ""));
        }
        if (isAction(trimmed)) {
            return new VoiceRequest(trimmed, "");
        }
        return new VoiceRequest("reply", trimmed);
    }

    private boolean isAction(String value) {
        return "list".equals(value) || "set".equals(value)
                || "reply".equals(value) || "repeat".equals(value);
    }

    private boolean isReset(String keyword) {
        String lower = keyword.toLowerCase(Locale.ROOT);
        return "reset".equals(lower) || "default".equals(lower) || "默认".equals(keyword);
    }

    private record VoiceRequest(String action, String profile) {}
}
