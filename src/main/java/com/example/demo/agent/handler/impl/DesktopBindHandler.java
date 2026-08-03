package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 桌面客户端绑定确认处理器。
 *
 * <p>匹配用户在 ClawBot 发送的「绑定 &lt;ticket&gt;」口令，将 ticket 与当前微信用户 ID 关联，
 * 供桌面端轮询后领取 desktopToken。</p>
 */
@Order(1)
@Component
public class DesktopBindHandler implements MessageHandler {

    private static final Pattern BIND_PATTERN =
            Pattern.compile("(?i)^绑定\\s*([A-Za-z0-9_-]{6,})$");

    private final DesktopBindService bindService;

    /**
     * @param bindService 桌面绑定核心服务
     */
    public DesktopBindHandler(DesktopBindService bindService) {
        this.bindService = bindService;
    }

    /**
     * 判断是否为「绑定 &lt;ticket&gt;」口令。
     *
     * @param text 用户消息文本
     * @return 匹配绑定口令时返回 true
     */
    @Override
    public boolean matches(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return BIND_PATTERN.matcher(text.trim()).matches();
    }

    /**
     * 确认 ticket 与当前微信用户绑定，并回复成功或失败提示。
     *
     * @param ctx 消息上下文
     * @throws Exception 发送回复失败时抛出
     */
    @Override
    public void handle(AgentContext ctx) throws Exception {
        Matcher matcher = BIND_PATTERN.matcher(ctx.getContent().trim());
        if (!matcher.matches()) {
            return;
        }
        String ticket = matcher.group(1);
        if (bindService.confirm(ticket, ctx.getFromUserId())) {
            ctx.reply("绑定成功，请回到桌面。");
        } else {
            ctx.reply("绑定失败：绑定码无效或已过期，请回到桌面重新扫码。");
        }
    }
}
