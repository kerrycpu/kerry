package com.example.demo.agent.trace;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次用户消息触发的完整 Agent 链路会话。
 */
@Getter
public class AgentTraceSession {

    private final String userId;
    private final String userMessage;
    private final String messageType;
    private final long startedAtNanos = System.nanoTime();
    private final List<AgentTraceEvent> events = new ArrayList<>();

    @Setter
    private String handler;

    @Setter
    private String status = "success";

    @Setter
    private String finalReply;

    /** 累计 token 用量（一次请求可能多次 LLM 调用）。 */
    private int promptTokens;
    private int completionTokens;

    public void addTokenUsage(int prompt, int completion) {
        this.promptTokens += prompt;
        this.completionTokens += completion;
    }

    public String tokenUsageJson() {
        int total = promptTokens + completionTokens;
        if (total == 0) return null;
        return "{\"prompt_tokens\":" + promptTokens
                + ",\"completion_tokens\":" + completionTokens
                + ",\"total_tokens\":" + total + "}";
    }

    /**
     * @param userId       用户 ID
     * @param userMessage  展示用用户消息
     * @param messageType  text / image / voice / file / mixed
     */
    public AgentTraceSession(String userId, String userMessage, String messageType) {
        this.userId = userId;
        this.userMessage = userMessage;
        this.messageType = messageType;
    }

    /**
     * 追加纯时间点步骤。
     */
    public void mark(String stage) {
        addEvent(stage, null);
    }

    /**
     * 追加带正文的步骤。
     */
    public void addEvent(String stage, String text) {
        long offsetMs = (System.nanoTime() - startedAtNanos) / 1_000_000;
        events.add(new AgentTraceEvent(offsetMs, stage,
                text == null || text.isBlank() ? null : text));
    }

    /**
     * @return 不可变事件列表
     */
    public List<AgentTraceEvent> events() {
        return Collections.unmodifiableList(events);
    }

    /**
     * @return 本次处理总耗时（毫秒）
     */
    public long totalLatencyMs() {
        return (System.nanoTime() - startedAtNanos) / 1_000_000;
    }
}
