package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Order(2)
@Component
public class VersionHandler implements MessageHandler {

    private static final String VERSION = "v1.0.0";

    @Override
    public boolean matches(String text) {
        return "version".equalsIgnoreCase(text);
    }

    @Override
    public void handle(AgentContext ctx) throws IOException {
        ctx.reply(VERSION);
    }

}
