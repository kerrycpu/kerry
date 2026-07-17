package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Order(3)
@Component
public class StatusHandler implements MessageHandler {

    @Override
    public boolean matches(String text) {
        return "status".equalsIgnoreCase(text);
    }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply("程序运行中...");
    }

}
