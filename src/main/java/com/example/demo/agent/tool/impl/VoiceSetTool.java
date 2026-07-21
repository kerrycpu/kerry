package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import com.example.demo.service.speech.voice.VoiceProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * 持久切换用户默认 TTS 音色。
 */
@Component
@RequiredArgsConstructor
public class VoiceSetTool implements Tool {

    private final VoicePreferenceService voicePreferenceService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code voice_set}
     */
    @Override
    public String name() {
        return "voice_set";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "持久切换用户默认 TTS 音色，影响后续语音回复。"
                + "用户说「以后用女声」「切换成童声」「改回默认音色」时调用；"
                + "input 填音色名/关键词/reset，留空查看列表。";
    }

    /**
     * {@inheritDoc}
     *
     * @param input 音色关键词或 reset
     * @return 切换结果或音色列表
     */
    @Override
    public String execute(String input) {
        return execute("", input);
    }

    /**
     * 按关键词持久切换用户默认音色。
     *
     * @param userId 当前用户 ID
     * @param input  音色关键词，留空返回列表；{@code reset} 恢复默认
     * @return 切换确认、未知音色提示或音色列表
     */
    @Override
    public String execute(String userId, String input) {
        if (input == null || input.isBlank()) {
            return voicePreferenceService.formatList(userId);
        }
        String keyword = input.trim();
        if (isReset(keyword)) {
            voicePreferenceService.reset(userId);
            return "已恢复默认音色：" + voicePreferenceService.currentProfile(userId).describe();
        }
        Optional<VoiceProfile> profile = voicePreferenceService.findProfile(keyword);
        if (profile.isEmpty()) {
            return voicePreferenceService.unknownHint();
        }
        voicePreferenceService.applyPersistent(userId, profile.get());
        return voicePreferenceService.confirmPersistent(profile.get());
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具结果可直接回复用户
     */
    @Override
    public boolean directReply() {
        return true;
    }

    /**
     * 判断用户消息是否为持久切换音色意图。
     *
     * @param userMessage 用户消息文本
     * @return 可能为切换默认音色意图时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        return VoiceToolSupport.maySetVoice(userMessage);
    }

    private boolean isReset(String keyword) {
        String k = keyword.toLowerCase(Locale.ROOT);
        return "reset".equals(k) || "default".equals(k) || "默认".equals(keyword);
    }
}
