package com.example.demo.agent.memory.h2;

import com.example.demo.agent.trace.AgentTraceEvent;
import com.example.demo.agent.trace.AgentTraceSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Agent 执行链路追踪与对话持久化（H2 文件库 {@code ./data/chatdb}）。
 */
@Slf4j
@Component
public class TraceStore {

    private final JdbcTemplate db;
    private final ObjectMapper objectMapper;

    /**
     * @param db           Spring JDBC 模板
     * @param objectMapper JSON 序列化
     */
    public TraceStore(JdbcTemplate db, ObjectMapper objectMapper) {
        this.db = db;
        this.objectMapper = objectMapper;
    }

    /**
     * 持久化单条对话消息。
     *
     * @param userId  用户 ID
     * @param role    user / assistant
     * @param content 消息正文
     */
    public void saveConversation(String userId, String role, String content) {
        try {
            db.update("INSERT INTO conversations (user_id, role, content) VALUES (?, ?, ?)",
                    userId, role, content);
        } catch (Exception e) {
            log.error("H2 对话写入失败 userId={}: {}", userId, e.getMessage());
        }
    }

    /**
     * 持久化一次完整 Agent 链路（含事件时间线 JSON）。
     */
    public void saveTraceSession(AgentTraceSession session) {
        try {
            String eventsJson = objectMapper.writeValueAsString(session.events());
            db.update("""
                    INSERT INTO agent_trace_sessions
                    (user_id, user_message, message_type, handler, status,
                     final_reply, total_latency_ms, events)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    session.getUserId(),
                    session.getUserMessage(),
                    session.getMessageType(),
                    session.getHandler(),
                    session.getStatus(),
                    session.getFinalReply(),
                    session.totalLatencyMs(),
                    eventsJson);
        } catch (Exception e) {
            log.error("H2 链路追踪写入失败 userId={}: {}", session.getUserId(), e.getMessage());
        }
    }

    /**
     * 读取最近若干轮对话（按时间正序）。
     *
     * @param userId    用户 ID
     * @param maxRounds 最多轮次（每轮 user+assistant 两条）
     * @return 消息列表；无记录时返回空列表
     */
    public List<ConversationMessage> loadRecentMessages(String userId, int maxRounds) {
        int limit = Math.max(maxRounds, 1) * 2;
        return db.query("""
                SELECT role, content FROM (
                    SELECT role, content, created_at
                    FROM conversations
                    WHERE user_id = ?
                    ORDER BY created_at DESC
                    LIMIT ?
                ) recent
                ORDER BY created_at ASC
                """,
                (rs, rowNum) -> new ConversationMessage(
                        rs.getString("role"), rs.getString("content")),
                userId, limit);
    }

    /**
     * @param userId 用户 ID
     * @return 最近一条 assistant 消息；无则空字符串
     */
    public String getLastAssistantReply(String userId) {
        List<String> replies = db.query("""
                SELECT content FROM conversations
                WHERE user_id = ? AND role = 'assistant'
                ORDER BY created_at DESC
                LIMIT 1
                """,
                (rs, rowNum) -> rs.getString("content"),
                userId);
        return replies.isEmpty() ? "" : replies.getFirst();
    }

    /**
     * H2 对话表单条消息。
     *
     * @param role    user / assistant
     * @param content 正文
     */
    public record ConversationMessage(String role, String content) {}
}
