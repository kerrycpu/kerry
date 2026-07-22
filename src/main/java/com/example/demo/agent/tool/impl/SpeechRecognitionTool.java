package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.service.speech.asr.SpeechService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 语音识别 Tool：LLM 调用时从 {@link ContextMemory} 读取暂存语音并执行 ASR。
 */
@Slf4j
@Component
@RequiredArgsConstructor
/**
 * 语音识别 Tool：LLM 调用时从 ContextMemory 取暂存语音，调 BaiduSpeechService 转文字返回。
 */
public class SpeechRecognitionTool implements Tool {

    private final ContextMemory contextMemory;
    private final SpeechService speechService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code speech_recognition}
     */
    @Override
    public String name() { return "speech_recognition"; }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "识别用户发送的语音内容，返回识别出的文字。"
                + "仅当用户本条消息包含语音且尚未识别时调用；"
                + "input 可留空或 userId:xxx。";
    }

    /**
     * 判断当前用户是否有暂存语音可供识别。
     *
     * @param userId      用户 ID
     * @param userMessage 用户消息文本
     * @return 存在暂存语音时返回 true
     */
    @Override
    public boolean supports(String userId, String userMessage) {
        return userId != null && contextMemory.getPendingVoiceBytes(userId) != null;
    }

    /**
     * {@inheritDoc}
     *
     * @param input LLM 传入参数
     * @return 识别结果文本
     */
    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    /**
     * 读取暂存语音字节并调用 ASR 服务识别。
     *
     * @param userId 当前用户 ID
     * @param input  LLM 传入参数，可含 {@code userId:xxx} 前缀
     * @return 识别出的文字；无语音或识别失败时返回提示信息
     */
    @Override
    /** LlmService(ToolRegistry) → 此方法：从 ContextMemory 取暂存语音 → BaiduSpeechService → 返回识别文字 */
    public String execute(String userId, String input) {
        String resolvedUserId = resolveUserId(userId, input);
        byte[] voiceBytes = contextMemory.getPendingVoiceBytes(resolvedUserId);
        if (voiceBytes == null) {
            return "当前没有可用的语音数据，请让用户重新发送";
        }

        String text = speechService.recognize(voiceBytes, 0, 8000);
        contextMemory.clearPendingVoice(resolvedUserId);
        log.info("ASR完成, userId={}, {}字", resolvedUserId, text.length());
        return text.isBlank() ? "未能识别出文字" : text;
    }

    private String resolveUserId(String sessionUserId, String input) {
        if (input != null && input.startsWith("userId:")) {
            int end = input.indexOf(' ', 7);
            return end > 0 ? input.substring(7, end) : input.substring(7);
        }
        return sessionUserId != null ? sessionUserId : input;
    }
}
