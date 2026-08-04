package com.example.demo.agent.trace;

import com.example.demo.agent.memory.h2.TraceStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 当前线程内的 Agent 链路记录器。
 *
 * <p>事件只存阶段标识、时间点，以及有业务含义的正文（用户话、工具结果、回复等），
 * 不存耗时、字节数等日志噪声。</p>
 */
@Component
@RequiredArgsConstructor
public class AgentTraceRecorder {

    private static final int MAX_TEXT_LEN = 500;

    private final TraceStore traceStore;
    private final ThreadLocal<AgentTraceSession> current = new ThreadLocal<>();

    /**
     * 开始记录一条新消息的链路。
     */
    public void begin(String userId, String userMessage, String messageType) {
        current.set(new AgentTraceSession(userId, userMessage, messageType));
    }

    /**
     * 记录纯时间点步骤。
     */
    public void mark(String stage) {
        AgentTraceSession session = current.get();
        if (session != null) {
            session.mark(stage);
        }
    }

    /**
     * 记录带正文的步骤。
     */
    public void text(String stage, String content) {
        AgentTraceSession session = current.get();
        if (session != null) {
            session.addEvent(stage, truncate(content));
        }
    }

    /**
     * 记录匹配到的 Handler。
     */
    public void setHandler(String handler) {
        AgentTraceSession session = current.get();
        if (session != null) {
            session.setHandler(handler);
            text("handler", handler);
        }
    }

    /**
     * 记录最终回复正文。
     */
    public void setFinalReply(String reply) {
        AgentTraceSession session = current.get();
        if (session != null) {
            session.setFinalReply(truncate(reply));
        }
    }

    /**
     * 记录工具调用：{@code 工具名(入参) → 结果}。
     */
    public void tool(String toolName, String input, String result) {
        text("tool", toolName + "(" + truncate(input) + ") → " + truncate(result));
    }

    /** 累计本轮 Token 用量。 */
    public void addTokenUsage(int promptTokens, int completionTokens) {
        AgentTraceSession session = current.get();
        if (session != null) session.addTokenUsage(promptTokens, completionTokens);
    }

    /**
     * 标记链路失败。
     */
    public void fail(String reason) {
        AgentTraceSession session = current.get();
        if (session != null) {
            session.setStatus("failure");
            text("error", reason);
        }
    }

    /**
     * 持久化并清理当前线程会话。
     */
    public void finish() {
        AgentTraceSession session = current.get();
        if (session == null) {
            return;
        }
        try {
            traceStore.saveTraceSession(session);
        } finally {
            current.remove();
        }
    }

    /**
     * @return 当前线程是否有活跃链路
     */
    public boolean isActive() {
        return current.get() != null;
    }

    /**
     * @param value 原始字符串
     * @return 截断后的字符串
     */
    public static String truncate(String value) {
        if (value == null) {
            return "";
        }
        if (value.length() <= MAX_TEXT_LEN) {
            return value;
        }
        return value.substring(0, MAX_TEXT_LEN) + "…";
    }
}
