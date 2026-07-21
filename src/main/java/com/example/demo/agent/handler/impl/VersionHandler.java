package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 版本信息命令处理器。
 *
 * <p>匹配 {@code version}，直接返回当前 Agent 版本号，不经过 LLM。</p>
 */
@Order(2)
@Component
public class VersionHandler implements MessageHandler {

    private static final String VERSION = "v1.0.0";

    /**
     * 判断是否为 version 命令。
     *
     * @param text 用户消息文本
     * @return 文本为 {@code version}（忽略大小写）时返回 true
     */
    @Override
    public boolean matches(String text) {
        return "version".equalsIgnoreCase(text);
    }

    /**
     * 回复当前版本号。
     *
     * @param ctx 消息上下文
     * @throws IOException 发送回复失败时抛出
     */
    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply(VERSION);
    }

}
