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
 * 为本轮回复启用 TTS 语音输出（可选指定临时音色）。
 *
 * <p>LLM 在生成正文前先调用；正文生成后由 ChatHandler 经
 * {@link com.example.demo.service.reply.ReplyService} 合成 MP3。</p>
 */
@Component
@RequiredArgsConstructor
/**
 * 语音回复标记 Tool：LLM 调用后 ChatHandler 在发送回复时优先走 TTS 合成 MP3。
 */
public class VoiceReplyTool implements Tool {

    private final ContextMemory contextMemory;
    private final VoicePreferenceService voicePreferenceService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code voice_reply}
     */
    @Override
    public String name() {
        return "voice_reply";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "为本轮助手回复启用 TTS 语音朗读（发 MP3）。"
                + "用户要求「语音回复」「用童声/男声/女声回答」且需要你先回答新问题时调用；"
                + "input 填音色名（女声/男声/童声等），不需要指定音色则留空。"
                + "调用后继续用自然语言回答用户，不要在正文里写舞台说明。";
    }

    /**
     * {@inheritDoc}
     *
     * @param input 音色关键词
     * @return 启用确认信息
     */
    @Override
    public String execute(String input) {
        return execute("", input);
    }

    /**
     * 设置本轮 TTS 选项并返回确认信息。
     *
     * @param userId 当前用户 ID
     * @param input  可选音色关键词
     * @return 启用确认或未知音色提示
     */
    @Override
    public String execute(String userId, String input) {
        Optional<VoiceProfile> profile = voicePreferenceService.findProfile(input);
        if (profile.isEmpty() && input != null && !input.isBlank()) {
            return voicePreferenceService.unknownHint();
        }
        contextMemory.setVoiceReplyOptions(userId, VoiceReplyOptions.enabled(profile));
        return profile.map(p -> "已启用语音回复，音色：" + p.describe())
                .orElse("已启用语音回复，将使用当前默认音色");
    }

    /**
     * 判断用户消息是否可能要求语音回复。
     *
     * @param userMessage 用户消息文本
     * @return 可能为语音回复意图时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        return VoiceToolSupport.mayEnableVoiceReply(userMessage);
    }
}
