package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Order(1)
@Component
public class HelpHandler implements MessageHandler {

    @Override
    public boolean matches(String text) {
        return "help".equalsIgnoreCase(text) || "帮助".equals(text);
    }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply("""
                help       - 显示帮助信息
                version    - 显示版本
                status     - 显示程序状态
                weather    - 查询天气 (例: weather 北京)
                testilink  - 测试 ilink 联通
                exit       - 退出程序""");
    }

}
