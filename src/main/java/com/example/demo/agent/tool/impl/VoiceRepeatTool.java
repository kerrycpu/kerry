package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.VoiceReplyOptions;
import com.example.demo.agent.tool.Tool;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import com.example.demo.service.speech.voice.VoiceProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 用 TTS 朗读上一轮助手回复（可换音色），不再重新生成内容。
 */
@Component
@RequiredArgsConstructor
public class VoiceRepeatTool implements Tool {

    private final ContextMemory contextMemory;
    private final VoicePreferenceService voicePreferenceService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code voice_repeat}
     */
    @Override
    public String name() {
        return "voice_repeat";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "用 TTS 朗读上一轮助手回复（发 MP3），不重新生成内容。"
                + "用户说「再说一次」「用男声语音回复」「用童声再读一遍」等时调用；"
                + "input 填音色名（男声/童声/女声等），不需要换音色则留空。";
    }

    /**
     * {@inheritDoc}
     *
     * @param input 可选音色关键词
     * @return 上一轮回复文本或提示信息
     */
    @Override
    public String execute(String input) {
        return execute("", input);
    }

    /**
     * 读取上一轮回复并设置 TTS 选项。
     *
     * @param userId 当前用户 ID
     * @param input  可选音色关键词
     * @return 上一轮助手回复；无历史时返回提示
     */
    @Override
    public String execute(String userId, String input) {
        String lastReply = contextMemory.getLastAssistantReply(userId);
        if (lastReply.isBlank()) {
            return "暂无上一句可朗读的内容，请先提问。";
        }
        Optional<VoiceProfile> profile = voicePreferenceService.findProfile(input);
        if (profile.isEmpty() && input != null && !input.isBlank()) {
            return voicePreferenceService.unknownHint();
        }
        contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.enabled(profile));
        return lastReply;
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
     * 判断用户消息是否要求重复朗读上一轮回复。
     *
     * @param userMessage 用户消息文本
     * @return 可能为重复朗读意图时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        return VoiceToolSupport.mayRepeat(userMessage);
    }
}
