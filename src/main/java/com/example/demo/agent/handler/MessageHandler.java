package com.example.demo.agent.handler;

import com.example.demo.agent.AgentContext;

import java.io.IOException;

/**
 * 消息处理器——每个 handler 负责一类消息
 */
public interface MessageHandler {

    /** 能处理这条消息吗？ */
    boolean matches(String text);

    /** 处理 */
    void handle(AgentContext ctx) throws IOException;

}
