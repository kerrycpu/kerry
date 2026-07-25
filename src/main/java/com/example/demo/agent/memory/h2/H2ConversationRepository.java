package com.example.demo.agent.memory.h2;

import com.example.demo.agent.memory.ConversationMessage;
import com.example.demo.agent.memory.ConversationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * H2 对话历史持久化（Phase 1 默认实现；后续可切换 Redis）。
 */
@Slf4j
@Repository
@ConditionalOnProperty(name = "agent.memory.backend", havingValue = "h2", matchIfMissing = true)
public class H2ConversationRepository implements ConversationRepository {

    private final JdbcTemplate db;

    /**
     * @param db Spring JDBC 模板
     */
    public H2ConversationRepository(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void append(String userId, String role, String content) {
        try {
            db.update("INSERT INTO conversations (user_id, role, content) VALUES (?, ?, ?)",
                    userId, role, content);
        } catch (Exception e) {
            log.error("H2 对话写入失败 userId={}: {}", userId, e.getMessage());
        }
    }

    @Override
    public List<ConversationMessage> loadRecent(String userId, int maxRounds) {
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

    @Override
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
}
