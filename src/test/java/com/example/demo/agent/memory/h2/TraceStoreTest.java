package com.example.demo.agent.memory.h2;

import com.example.demo.agent.trace.AgentTraceSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TraceStore H2 读写测试（嵌入式内存库）。
 */
class TraceStoreTest {

    private TraceStore traceStore;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:trace_unit;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS conversations (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    user_id VARCHAR(128) NOT NULL,
                    role VARCHAR(16) NOT NULL,
                    content TEXT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS agent_trace_sessions (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    user_id VARCHAR(128) NOT NULL,
                    user_message TEXT NOT NULL,
                    message_type VARCHAR(32) NOT NULL,
                    handler VARCHAR(64),
                    status VARCHAR(16) NOT NULL DEFAULT 'success',
                    final_reply TEXT,
                    total_latency_ms BIGINT,
                    events CLOB NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        traceStore = new TraceStore(jdbc, new ObjectMapper());
    }

    @Test
    void saveAndLoadConversation() {
        traceStore.saveConversation("user-a", "user", "你好");
        traceStore.saveConversation("user-a", "assistant", "你好！");

        var messages = traceStore.loadRecentMessages("user-a", 5);
        assertEquals(2, messages.size());
        assertEquals("user", messages.getFirst().role());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("你好！", traceStore.getLastAssistantReply("user-a"));
    }

    @Test
    void saveTraceSession_persistsEventTimeline() {
        AgentTraceSession session = new AgentTraceSession("user-b", "北京天气", "text");
        session.setHandler("ChatHandler");
        session.mark("text");
        session.mark("llm");
        session.addEvent("tool", "weather(北京) → 晴");
        session.setFinalReply("北京今天晴");

        traceStore.saveTraceSession(session);

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_trace_sessions WHERE user_id = ?",
                Integer.class, "user-b");
        assertEquals(1, count);

        String events = jdbc.queryForObject(
                "SELECT events FROM agent_trace_sessions WHERE user_id = ?",
                String.class, "user-b");
        assertTrue(events.contains("\"stage\":\"tool\""));
        assertTrue(events.contains("weather"));
    }
}
