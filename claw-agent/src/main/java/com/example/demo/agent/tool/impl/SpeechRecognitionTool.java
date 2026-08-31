package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.pending.PendingVoiceData;
import com.example.demo.agent.tool.Tool;
import com.example.demo.service.speech.asr.SpeechService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 语音识别 Tool：读取 ContextMemory 暂存语音，调用 ASR 转文字。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SpeechRecognitionTool implements Tool {

    private final ContextMemory contextMemory;
    private final SpeechService speechService;

    @Override
    public String name() {
        return "speech_recognition";
    }

    @Override
    public String description() {
        return "将用户发送的语音转为文字。用户发语音消息时调用；input 可含 userId:xxx 前缀。";
    }

    /**
     * 仅有暂存语音时才暴露给 LLM（有状态工具）。
     */
    @Override
    public boolean supports(String userId, String userMessage) {
        return userId != null && contextMemory.getPendingVoice(userId) != null;
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    @Override
    public String execute(String userId, String input) {
        String resolvedUserId = resolveUserId(userId, input);
        PendingVoiceData voice = contextMemory.getPendingVoice(resolvedUserId);
        if (voice == null) {
            return "当前没有可用的语音数据，请让用户重新发送";
        }

        String text = speechService.recognize(voice.bytes(), voice.encodeType(), voice.sampleRate());
        contextMemory.clearPendingVoice(resolvedUserId);
        log.info("ASR完成, userId={}, encodeType={}, sampleRate={}, {}字",
                resolvedUserId, voice.encodeType(), voice.sampleRate(), text.length());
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
