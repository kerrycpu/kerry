package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 列出 bot 支持的 TTS 音色列表。
 */
@Component
@RequiredArgsConstructor
public class VoiceListTool implements Tool {

    private final VoicePreferenceService voicePreferenceService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code voice_list}
     */
    @Override
    public String name() {
        return "voice_list";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "列出 bot 支持的全部 TTS 音色与说明。"
                + "用户询问有哪些音色/什么声音/支持哪些声线时使用；"
                + "input 留空。";
    }

    /**
     * {@inheritDoc}
     *
     * @param input LLM 传入参数（可忽略）
     * @return 格式化音色列表
     */
    @Override
    public String execute(String input) {
        return voicePreferenceService.formatList("");
    }

    /**
     * 返回指定用户可见的音色列表。
     *
     * @param userId 当前用户 ID
     * @param input  LLM 传入参数（可忽略）
     * @return 格式化音色列表
     */
    @Override
    public String execute(String userId, String input) {
        return voicePreferenceService.formatList(userId);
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
     * 判断用户消息是否在询问可用音色。
     *
     * @param userMessage 用户消息文本
     * @return 可能为音色列表意图时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        return VoiceToolSupport.mayListVoices(userMessage);
    }
}
