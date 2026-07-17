package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Order(99)
@Component
public class DefaultHandler implements MessageHandler {

    @Override
    public boolean matches(String text) {
        return true;
    }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply("收到: " + ctx.getContent() + "\n输入 help 查看可用命令");
    }

}
