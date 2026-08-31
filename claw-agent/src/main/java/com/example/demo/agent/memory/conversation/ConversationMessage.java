package com.example.demo.agent.memory.conversation;

/**
 * 单条对话消息。
 *
 * @param role    user / assistant
 * @param content 正文
 */
public record ConversationMessage(String role, String content) {}
