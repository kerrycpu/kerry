package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 帮助命令处理器。
 *
 * <p>匹配 "help" / "帮助"，直接返回命令列表，不经过 LLM。</p>
 * <p>排在 {@code @Order(1)}——最先匹配，避免被 ChatHandler 吃掉。</p>
 */
@Order(1)
@Component
public class HelpHandler implements MessageHandler {

    /**
     * 判断是否为 help / 帮助 命令。
     *
     * @param text 用户消息文本
     * @return 匹配 help 或 帮助 时返回 true
     */
    @Override
    public boolean matches(String text) {
        return "help".equalsIgnoreCase(text) || "帮助".equals(text);
    }

    /**
     * 回复可用命令列表。
     *
     * @param ctx 消息上下文
     * @throws Exception 发送回复失败时抛出
     */
    @Override
    /** 匹配 "help" → 直接返回命令列表（不调 LLM） */
    public void handle(AgentContext ctx) throws Exception {
        ctx.reply("""
                help       - 显示帮助
                version    - 版本信息
                status     - 运行状态
                清空记忆   - 清除对话/工作/长期记忆与知识库（测试用）
                绑定 <码>  - 确认桌面客户端绑定（扫码后发送）
                voice      - 切换音色 (例: voice 女声 / voice reset)
                也可直接说：北京天气、用童声自我介绍、有什么 tool 能用
                testilink  - 测试 ilink 联通""");
    }

}
