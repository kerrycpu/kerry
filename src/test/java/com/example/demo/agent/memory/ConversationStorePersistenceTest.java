package com.example.demo.agent.memory;

import com.example.demo.agent.memory.h2.TraceStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 重启后会话应从 H2 恢复（内存为空时读库）。
 */
class ConversationStorePersistenceTest {

    private TraceStore traceStore;
    private ConversationStore store;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:conv_unit;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS conversations (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    user_id VARCHAR(128) NOT NULL,
                    role VARCHAR(16) NOT NULL,
                    content TEXT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        traceStore = new TraceStore(jdbc, new ObjectMapper());
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        store = new ConversationStore(clock, Duration.ofHours(1), 100, traceStore);
    }

    @Test
    void buildHistory_loadsFromH2AfterSimulatedRestart() {
        store.append("user", "问题1", "回答1");

        ConversationStore restarted = new ConversationStore(
                Clock.systemUTC(), Duration.ofHours(1), 100, traceStore);

        String history = restarted.buildHistory("user");
        assertTrue(history.contains("问题1"));
        assertTrue(history.contains("回答1"));
    }
}
