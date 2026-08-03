package com.example.demo.service.reply;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.ReplySender;
import com.example.demo.service.speech.tts.SynthesizedVoice;
import com.example.demo.service.speech.tts.TtsOptions;
import com.example.demo.service.speech.voice.VoicePreferenceResolver;
import com.example.demo.service.speech.voice.VoiceProfile;
import com.example.demo.service.speech.tts.VoiceSynthesisService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Optional;

/**
 * 统一回复出口：将 LLM 生成的文字发送给用户，并按需合成 MP3 语音。
 *
 * <p>短文字优先 TTS 发文件；超长或合成失败时降级纯文字。
 * 使用 sendFile 而非 sendVoice，因 iLink 不支持 bot 方向 VOICE 消息。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReplyService {

    private final VoiceSynthesisService voiceSynthesisService;
    private final VoicePreferenceResolver voicePreferenceResolver;

    @Value("${agent.reply.voice.enabled:true}")
    private boolean voiceReplyEnabled;
    @Value("${agent.reply.voice.max-chars:500}")
    private int maxVoiceChars;
    /** true=语音成功后额外再发一条文字（默认关，避免与文件说明重复） */
    @Value("${agent.reply.voice.text-fallback:false}")
    private boolean textFallback;

    /**
     * 用户发送语音消息后的回复，强制尝试 TTS。
     *
     * @param ctx  消息上下文，含 userId 与 iLink 客户端
     * @param text LLM 生成的回复文字
     * @throws IOException 发送消息失败时抛出
     */
    public void replyAfterVoiceInput(AgentContext ctx, String text) throws IOException {
        replyPreferringVoice(ctx, text, true, Optional.empty());
    }

    /**
     * 发送回复，可选优先语音。
     *
     * @param ctx         消息上下文
     * @param text        LLM 回复文字
     * @param preferVoice true 时优先尝试 TTS（用户发语音或 Tool 标记语音回复）
     * @throws IOException 发送消息失败时抛出
     */
    /** ChatHandler → 此方法 → preferVoice? 短→TTS合成MP3→sendFile，长→纯文字；TTS失败降级文字 */
    public void replyPreferringVoice(AgentContext ctx, String text, boolean preferVoice)
            throws IOException {
        replyPreferringVoice(ctx, text, preferVoice, Optional.empty());
    }

    /**
     * 发送回复，支持临时音色覆盖。
     *
     * @param ctx           消息上下文
     * @param text          LLM 回复文字
     * @param preferVoice   true 时优先尝试 TTS
     * @param voiceOverride 本条消息临时指定音色（如「用女声告诉我…」），无则使用用户偏好
     * @throws IOException 发送消息失败时抛出
     */
    /** ChatHandler → 此方法 → preferVoice? 短→TTS合成MP3→sendFile，长→纯文字；TTS失败降级文字 */
    public void replyPreferringVoice(
            AgentContext ctx, String text, boolean preferVoice, Optional<VoiceProfile> voiceOverride)
            throws IOException {
        replyPreferringVoice(ctx.getFromUserId(), ctx.getReplySender(), ctx.getClient(),
                text, preferVoice, voiceOverride);
    }

    /**
     * 通过指定 iLink 客户端发送回复（供异步 outbound 延迟文字使用）。
     *
     * @param userId        用户 ID
     * @param client        iLink 客户端
     * @param text          LLM 回复文字
     * @param preferVoice   true 时优先尝试 TTS
     * @param voiceOverride 本条消息临时指定音色
     * @throws IOException 发送消息失败时抛出
     */
    public void replyPreferringVoice(
            String userId, ILinkClient client, String text,
            boolean preferVoice, Optional<VoiceProfile> voiceOverride)
            throws IOException {
        ReplySender sender = client != null ? com.example.demo.agent.IlinkReplySender.from(client) : null;
        replyPreferringVoice(userId, sender, client, text, preferVoice, voiceOverride);
    }

    /**
     * 通过 {@link ReplySender} 发送回复；通道是否支持语音由 {@link ReplySender#supportsVoiceFile()} 决定。
     *
     * @param userId        用户 ID
     * @param sender        回复出口
     * @param client        iLink 客户端（仅兼容旧链路，可为 null）
     * @param text          LLM 回复文字
     * @param preferVoice   true 时优先尝试 TTS
     * @param voiceOverride 本条消息临时指定音色
     * @throws IOException 发送消息失败时抛出
     */
    public void replyPreferringVoice(
            String userId, ReplySender sender, ILinkClient client, String text,
            boolean preferVoice, Optional<VoiceProfile> voiceOverride)
            throws IOException {
        if (sender != null && sender.supportsVoiceFile()
                && preferVoice && shouldReplyWithVoice(text)) {
            TtsOptions options = voicePreferenceResolver.toTtsOptions(userId, voiceOverride);
            var voice = voiceSynthesisService.synthesize(text, options);
            if (voice.isPresent()) {
                sendAsFile(userId, sender, voice.get());
                if (textFallback) {
                    sender.sendText(userId, text);
                }
                return;
            }
            log.warn("语音合成失败，改发文字");
        } else if (preferVoice && text != null && text.length() > maxVoiceChars) {
            log.info("回复 {} 字，超过 {} 字上限，改发文字", text.length(), maxVoiceChars);
        }
        // 桌面真流式已边生成边下发正文，避免再整段 sendText 重复刷屏
        if (sender != null && sender.hasStreamedText()) {
            log.info("LATENCY stage=reply skipped_duplicate_text textLength={}",
                    text == null ? 0 : text.length());
            return;
        }
        long started = System.nanoTime();
        try {
            sender.sendText(userId, text);
        } finally {
            log.info("LATENCY stage=reply replyMs={} textLength={}",
                    (System.nanoTime() - started) / 1_000_000, text == null ? 0 : text.length());
        }
    }

    /** 判断是否满足语音回复条件（开关、非空、未超长）。 */
    private boolean shouldReplyWithVoice(String text) {
        return voiceReplyEnabled && text != null && !text.isBlank()
                && text.length() <= maxVoiceChars;
    }

    /**
     * 将合成音频作为文件消息发送（微信走 iLink 文件消息；桌面走 {@code file} 事件，前端内联播放）。
     *
     * @param userId 用户 ID
     * @param sender 回复出口
     * @param voice  合成结果（MP3 字节及文件名）
     * @throws IOException 发送失败时抛出
     */
    private void sendAsFile(String userId, ReplySender sender, SynthesizedVoice voice) throws IOException {
        long started = System.nanoTime();
        try {
            sender.sendFile(userId, voice.bytes(), voice.fileName(), "语音回复");
        } finally {
            log.info("LATENCY stage=audio_file replyMs={} audioBytes={}",
                    (System.nanoTime() - started) / 1_000_000, voice.bytes().length);
        }
    }
}
