package com.example.demo.desktop;

/**
 * 桌面端流式聊天请求体。
 *
 * @param sessionId 客户端会话 ID，后端映射为 {@code desktop:sessionId}
 * @param message   用户输入文字
 */
public record DesktopChatRequest(String sessionId, String message) {
}
