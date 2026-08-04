package com.example.demo.agent.memory.longterm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StreamUtils;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * PostgreSQL + pgvector 长期记忆实现。
 */
@Slf4j
@Repository
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class PgvectorLongTermMemoryRepository implements LongTermMemoryRepository {

    private final JdbcTemplate jdbc;

    public PgvectorLongTermMemoryRepository(@Qualifier("longTermJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 启动时初始化 pgvector 扩展与表结构。
     */
    @PostConstruct
    void initSchema() {
        try {
            String sql = StreamUtils.copyToString(
                    new ClassPathResource("schema-long-term.sql").getInputStream(),
                    StandardCharsets.UTF_8);
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    jdbc.execute(trimmed);
                }
            }
            log.info("长期记忆表结构初始化完成");
        } catch (Exception e) {
            log.error("长期记忆表结构初始化失败: {}", e.getMessage());
        }
    }

    @Override
    public void save(String userId, String fact, float[] embedding, String type) {
        try {
            jdbc.update(
                    "INSERT INTO long_term_memories (user_id, fact, embedding, type) VALUES (?, ?, ?::vector, ?)",
                    userId, fact, toVectorLiteral(embedding), type);
        } catch (Exception e) {
            log.error("长期记忆写入失败 userId={}: {}", userId, e.getMessage());
        }
    }

    @Override
    public List<String> searchSimilarByType(String userId, float[] queryEmbedding, int limit, String type) {
        try {
            return jdbc.query("""
                            SELECT fact FROM long_term_memories
                            WHERE user_id = ? AND type = ?
                            ORDER BY embedding <=> ?::vector
                            LIMIT ?
                            """,
                    (rs, rowNum) -> rs.getString("fact"),
                    userId, type, toVectorLiteral(queryEmbedding), Math.max(limit, 1));
        } catch (Exception e) {
            log.error("长期记忆检索失败 userId={} type={}: {}", userId, type, e.getMessage());
            return List.of();
        }
    }

    @Override
    public List<String> searchSimilar(String userId, float[] queryEmbedding, int limit) {
        try {
            return jdbc.query("""
                            SELECT fact FROM long_term_memories
                            WHERE user_id = ?
                            ORDER BY embedding <=> ?::vector
                            LIMIT ?
                            """,
                    (rs, rowNum) -> rs.getString("fact"),
                    userId, toVectorLiteral(queryEmbedding), Math.max(limit, 1));
        } catch (Exception e) {
            log.error("长期记忆检索失败 userId={}: {}", userId, e.getMessage());
            return List.of();
        }
    }

    @Override
    public int deleteByUserId(String userId) {
        try {
            return jdbc.update("DELETE FROM long_term_memories WHERE user_id = ?", userId);
        } catch (Exception e) {
            log.error("长期记忆删除失败 userId={}: {}", userId, e.getMessage());
            return 0;
        }
    }

    @Override
    public int deleteByUserIdAndType(String userId, String type) {
        try {
            return jdbc.update(
                    "DELETE FROM long_term_memories WHERE user_id = ? AND type = ?", userId, type);
        } catch (Exception e) {
            log.error("长期记忆删除失败 userId={} type={}: {}", userId, type, e.getMessage());
            return 0;
        }
    }

    private static String toVectorLiteral(float[] embedding) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(embedding[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}
