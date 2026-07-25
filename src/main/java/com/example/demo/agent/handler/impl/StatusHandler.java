package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 运行状态命令处理器。
 *
 * <p>匹配 {@code status}，直接返回程序运行状态，不经过 LLM。</p>
 */
@Order(4)
@Component
public class StatusHandler implements MessageHandler {

    /**
     * 判断是否为 status 命令。
     *
     * @param text 用户消息文本
     * @return 文本为 {@code status}（忽略大小写）时返回 true
     */
    @Override
    public boolean matches(String text) {
        return "status".equalsIgnoreCase(text);
    }

    /**
     * 回复程序运行中提示。
     *
     * @param ctx 消息上下文
     * @throws IOException 发送回复失败时抛出
     */
    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply("程序运行中...");
    }

}
