package com.example.demo.agent.memory.h2;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * H2ConversationRepository 读写测试。
 */
class H2ConversationRepositoryTest {

    private H2ConversationRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:conv_repo_unit;DB_CLOSE_DELAY=-1", "sa", "");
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
    }

    @Test
    void saveAndLoadConversation() {
        repository.append("user-a", "user", "你好");
        repository.append("user-a", "assistant", "你好！");

        var messages = repository.loadRecent("user-a", 5);
        assertEquals(2, messages.size());
        assertEquals("user", messages.getFirst().role());
        assertEquals("assistant", messages.get(1).role());
        assertEquals("你好！", repository.getLastAssistantReply("user-a"));
    }
}
