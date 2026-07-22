package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 兜底处理器——永远返回 true，排在 {@code @Order(99)}。
 *
 * <p>正常流程下不会被触发（ChatHandler 已拦截所有文字），
 * 作为安全网防止意外漏网的消息白屏。</p>
 */
@Order(99)
@Component
public class DefaultHandler implements MessageHandler {

    /**
     * 兜底匹配：接受任意消息。
     *
     * @param text 用户消息文本
     * @return 始终返回 true
     */
    @Override
    public boolean matches(String text) {
        return true;
    }

    /**
     * 回复收到消息提示，引导用户输入 help。
     *
     * @param ctx 消息上下文
     * @throws Exception 发送回复失败时抛出
     */
    @Override
    /** 责任链兜底：永远匹配，回显原话 + 引导 help */
    public void handle(AgentContext ctx) throws Exception {
        ctx.reply("收到: " + ctx.getContent() + "\n输入 help 查看可用命令");
    }

}
