package com.example.demo.agent.memory.pending;

import com.example.demo.service.speech.voice.VoiceProfile;

import java.util.Optional;

/**
 * 异步图片 outbound 完成后待发送的 LLM 文字回复。
 *
 * @param text          回复正文
 * @param preferVoice   是否优先 TTS
 * @param voiceOverride 临时音色覆盖
 */
public record DeferredReply(String text, boolean preferVoice, Optional<VoiceProfile> voiceOverride) {}
