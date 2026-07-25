package com.example.demo.agent.memory;

import com.example.demo.agent.memory.h2.H2ConversationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 持久化层为唯一读源：重启或新建 Store 后仍能从 H2 恢复。
 */
class ConversationStorePersistenceTest {

    private H2ConversationRepository repository;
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
        repository = new H2ConversationRepository(jdbc);
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        store = new ConversationStore(clock, Duration.ofHours(1), 100, 100, 10, repository);
    }

    @Test
    void buildHistory_loadsFromH2AfterSimulatedRestart() {
        store.append("user", "问题1", "回答1");

        ConversationStore restarted = new ConversationStore(
                Clock.systemUTC(), Duration.ofHours(1), 100, 100, 10, repository);

        String history = restarted.buildHistory("user");
        assertTrue(history.contains("问题1"));
        assertTrue(history.contains("回答1"));
    }

    @Test
    void buildHistory_readsRepositoryNotStaleMemory() {
        for (int i = 0; i < 15; i++) {
            store.append("user", "q-%02d".formatted(i), "a-%02d".formatted(i));
        }

        String history = store.buildHistory("user");
        assertFalse(history.contains("q-00"));
        assertFalse(history.contains("q-04"));
        assertTrue(history.contains("q-05"));
        assertTrue(history.contains("q-14"));
        assertEquals(10, countUserLines(history));
    }

    @Test
    void getLastAssistantReply_readsFromRepository() {
        store.append("user", "问题", "最新回答");

        assertEquals("最新回答", store.getLastAssistantReply("user"));

        ConversationStore fresh = new ConversationStore(
                Clock.systemUTC(), Duration.ofHours(1), 100, 100, 10, repository);
        assertEquals("最新回答", fresh.getLastAssistantReply("user"));
    }

    private static int countUserLines(String history) {
        return (history.length() - history.replace("user:", "").length()) / "user:".length();
    }
}
