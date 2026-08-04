package com.example.demo.agent.scheduler;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.List;

/**
 * 定时任务 PostgreSQL 存储（复用 longTermJdbcTemplate）。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class ScheduledJobStore {

    private final JdbcTemplate jdbc;

    public ScheduledJobStore(
            @Qualifier("longTermJdbcTemplate") JdbcTemplate longTermJdbcTemplate) {
        this.jdbc = longTermJdbcTemplate;
    }

    @PostConstruct
    public void initTable() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS scheduled_jobs (
                    id                  BIGSERIAL PRIMARY KEY,
                    user_id             VARCHAR(128) NOT NULL,
                    cron_expr           VARCHAR(64),
                    fire_at             TIMESTAMP,
                    tool_name           VARCHAR(64)  NOT NULL,
                    tool_input          VARCHAR(1024),
                    description         VARCHAR(256),
                    job_type            VARCHAR(16)  NOT NULL DEFAULT 'RECURRING',
                    enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
                    last_fired_at       TIMESTAMP,
                    last_success_at     TIMESTAMP,
                    consecutive_failures INT         NOT NULL DEFAULT 0,
                    created_at          TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
                )""");
        try {
            jdbc.execute("CREATE INDEX IF NOT EXISTS idx_sj_user ON scheduled_jobs(user_id)");
        } catch (Exception e) {
            log.debug("索引可能已存在: {}", e.getMessage());
        }
        log.info("scheduled_jobs 表已就绪");
    }

    public ScheduledJob insert(ScheduledJob job) {
        Long id = jdbc.queryForObject(
                "INSERT INTO scheduled_jobs (user_id, cron_expr, fire_at, tool_name, tool_input, "
                        + "description, job_type, enabled, consecutive_failures) "
                        + "VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,
                job.userId(), job.cronExpr(), job.fireAt(), job.toolName(), job.toolInput(),
                job.description(), job.jobType(), job.enabled(), job.consecutiveFailures());
        return findById(id);
    }

    public ScheduledJob findById(Long id) {
        List<ScheduledJob> list = jdbc.query(
                "SELECT * FROM scheduled_jobs WHERE id = ?", ROW_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<ScheduledJob> findByUserId(String userId) {
        return jdbc.query(
                "SELECT * FROM scheduled_jobs WHERE user_id = ? ORDER BY created_at ASC",
                ROW_MAPPER, userId);
    }

    public List<ScheduledJob> findAllEnabled() {
        return jdbc.query(
                "SELECT * FROM scheduled_jobs WHERE enabled = TRUE ORDER BY created_at ASC",
                ROW_MAPPER);
    }

    public int countByUserId(String userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM scheduled_jobs WHERE user_id = ?", Integer.class, userId);
        return count == null ? 0 : count;
    }

    public void update(ScheduledJob job) {
        jdbc.update(
                "UPDATE scheduled_jobs SET cron_expr=?, fire_at=?, tool_name=?, tool_input=?, "
                        + "description=?, job_type=?, enabled=?, last_fired_at=?, "
                        + "last_success_at=?, consecutive_failures=? WHERE id=?",
                job.cronExpr(), job.fireAt(), job.toolName(), job.toolInput(),
                job.description(), job.jobType(), job.enabled(), job.lastFiredAt(),
                job.lastSuccessAt(), job.consecutiveFailures(), job.id());
    }

    public void deleteById(Long id) {
        jdbc.update("DELETE FROM scheduled_jobs WHERE id = ?", id);
    }

    private static final RowMapper<ScheduledJob> ROW_MAPPER = (rs, rowNum) ->
            new ScheduledJob(
                    rs.getLong("id"),
                    rs.getString("user_id"),
                    rs.getString("cron_expr"),
                    rs.getTimestamp("fire_at"),
                    rs.getString("tool_name"),
                    rs.getString("tool_input"),
                    rs.getString("description"),
                    rs.getString("job_type"),
                    rs.getBoolean("enabled"),
                    rs.getTimestamp("last_fired_at"),
                    rs.getTimestamp("last_success_at"),
                    rs.getInt("consecutive_failures"),
                    rs.getTimestamp("created_at"));
}
