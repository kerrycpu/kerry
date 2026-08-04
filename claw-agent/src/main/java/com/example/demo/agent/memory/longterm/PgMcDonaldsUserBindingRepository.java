package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.memory.McDonaldsUserBinding;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/**
 * 麦当劳用户绑定 PostgreSQL 持久化（复用长期记忆数据源 {@code longTermJdbcTemplate}）。
 *
 * <p>凭证类数据不入 pgvector 语义表，单独存 {@code mcdonalds_user_bindings}，避免被 RAG 召回。</p>
 */
@Slf4j
@Repository
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class PgMcDonaldsUserBindingRepository implements McDonaldsUserBindingRepository {

    private static final RowMapper<McDonaldsUserBinding> ROW_MAPPER = (rs, rowNum) ->
            new McDonaldsUserBinding(
                    rs.getString("phone"),
                    rs.getString("mcp_token"),
                    rs.getTimestamp("bound_at").toInstant());

    private final JdbcTemplate jdbc;

    /**
     * @param jdbc 长期记忆 PostgreSQL 模板
     */
    public PgMcDonaldsUserBindingRepository(
            @Qualifier("longTermJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 启动时建表。
     */
    @PostConstruct
    void initTable() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS mcdonalds_user_bindings (
                    user_id    VARCHAR(128) PRIMARY KEY,
                    phone      VARCHAR(20)   NOT NULL,
                    mcp_token  VARCHAR(2048) NOT NULL,
                    bound_at   TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
                )""");
        log.info("mcdonalds_user_bindings 表已就绪（PostgreSQL）");
    }

    @Override
    public Optional<McDonaldsUserBinding> findByUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        try {
            return jdbc.query("""
                            SELECT phone, mcp_token, bound_at
                            FROM mcdonalds_user_bindings
                            WHERE user_id = ?
                            """,
                    ROW_MAPPER,
                    userId).stream().findFirst();
        } catch (Exception e) {
            log.error("读取麦当劳绑定失败 userId={}: {}", userId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void upsert(String userId, McDonaldsUserBinding binding) {
        if (userId == null || userId.isBlank() || binding == null) {
            return;
        }
        Instant boundAt = binding.boundAt() != null ? binding.boundAt() : Instant.now();
        try {
            int updated = jdbc.update("""
                            UPDATE mcdonalds_user_bindings
                            SET phone = ?, mcp_token = ?, bound_at = ?
                            WHERE user_id = ?
                            """,
                    binding.phone(),
                    binding.mcpToken(),
                    Timestamp.from(boundAt),
                    userId);
            if (updated == 0) {
                jdbc.update("""
                                INSERT INTO mcdonalds_user_bindings (user_id, phone, mcp_token, bound_at)
                                VALUES (?, ?, ?, ?)
                                """,
                        userId,
                        binding.phone(),
                        binding.mcpToken(),
                        Timestamp.from(boundAt));
            }
        } catch (Exception e) {
            log.error("保存麦当劳绑定失败 userId={}: {}", userId, e.getMessage());
        }
    }

    @Override
    public void delete(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        try {
            jdbc.update("DELETE FROM mcdonalds_user_bindings WHERE user_id = ?", userId);
        } catch (Exception e) {
            log.error("删除麦当劳绑定失败 userId={}: {}", userId, e.getMessage());
        }
    }
}
