package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.service.speech.voice.VoicePreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 音色命令：voice / 音色。
 *
 * <p>{@code voice} 列表；{@code voice 女声} 切换；{@code voice reset} 恢复默认。</p>
 */
@Order(2)
@Component
@RequiredArgsConstructor
public class VoiceHandler implements MessageHandler {

    private static final Pattern VOICE_CMD = Pattern.compile(
            "^(?:/)?voice(?:\\s+(.*))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VOICE_CN = Pattern.compile("^音色(?:\\s+(.*))?$");

    private final VoicePreferenceService voicePreferenceService;

    /**
     * 判断是否为 voice / 音色 命令。
     *
     * @param text 用户消息文本
     * @return 匹配 voice 或 音色 命令时返回 true
     */
    @Override
    public boolean matches(String text) {
        if (text == null || text.isBlank()) return false;
        String trimmed = text.trim();
        return VOICE_CMD.matcher(trimmed).matches() || VOICE_CN.matcher(trimmed).matches();
    }

    /**
     * 按命令参数切换或列出音色。
     *
     * @param ctx 消息上下文
     * @throws IOException 发送回复失败时抛出
     */
    @Override
    /** AgentDispatcher → 此方法：检查媒体格式 → ASR 转文字 → LlmService.chat() → ReplyService 回复 */
    public void handle(AgentContext ctx) throws IOException {
        String arg = extractArg(ctx.getContent().trim());
        ctx.reply(voicePreferenceService.switchByKeyword(ctx.getFromUserId(), arg).message());
    }

    private String extractArg(String text) {
        Matcher en = VOICE_CMD.matcher(text);
        if (en.matches()) return en.group(1);
        Matcher cn = VOICE_CN.matcher(text);
        if (cn.matches()) return cn.group(1);
        return "";
    }
}
