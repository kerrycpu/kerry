package com.example.demo.agent.memory.session;

/**
 * 当前请求的会话上下文（ThreadLocal），用于对话记忆按 session 隔离。
 */
public final class SessionContext {

    private static final ThreadLocal<String> SESSION_ID = new ThreadLocal<>();

    private SessionContext() {}

    public static void setSessionId(String sessionId) {
        SESSION_ID.set(sessionId);
    }

    public static String getSessionId() {
        return SESSION_ID.get();
    }

    public static void clear() {
        SESSION_ID.remove();
    }
}
