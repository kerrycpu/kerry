package com.example.demo.agent.memory.h2;

import com.example.demo.agent.trace.AgentTraceSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import jakarta.annotation.PostConstruct;
import java.sql.Connection;

/**
 * Agent 执行链路追踪持久化（H2 文件库 {@code ./data/chatdb}）。
 *
 * <p>对话短期记忆已迁移至 Redis {@link com.example.demo.agent.memory.redis.RedisConversationRepository}。</p>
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
     * 启动时在主 H2 数据源上初始化 Trace 表结构。
     */
    @PostConstruct
    void initSchema() {
        try {
            db.execute((Connection connection) -> {
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("schema.sql"));
                return null;
            });
            log.info("H2 Trace 表结构初始化完成");
        } catch (Exception e) {
            log.error("H2 Trace 表结构初始化失败: {}", e.getMessage(), e);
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
            log.error("H2 链路追踪写入失败 userId={}: {}", session.getUserId(), e.getMessage(), rootCause(e));
        }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause == error ? error : cause;
    }
}
