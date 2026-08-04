package com.example.demo.agent.memory.h2;

import com.example.demo.agent.trace.AgentTraceSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import jakarta.annotation.PostConstruct;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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
            // 兼容旧表：H2 ALTER TABLE ADD COLUMN IF NOT EXISTS 未必支持，手动兜底
            try {
                db.execute("ALTER TABLE agent_trace_sessions ADD COLUMN token_usage_json CLOB");
            } catch (Exception ignored) {
                // 列已存在则忽略
            }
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
            String tokenJson = session.tokenUsageJson();
            log.info("TOKEN saveTraceSession userId={} tokenJson={}", session.getUserId(), tokenJson);
            db.update("""
                    INSERT INTO agent_trace_sessions
                    (user_id, user_message, message_type, handler, status,
                     final_reply, total_latency_ms, events, token_usage_json)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    session.getUserId(),
                    session.getUserMessage(),
                    session.getMessageType(),
                    session.getHandler(),
                    session.getStatus(),
                    session.getFinalReply(),
                    session.totalLatencyMs(),
                    eventsJson,
                    tokenJson);
        } catch (Exception e) {
            log.error("H2 链路追踪写入失败 userId={}: {}", session.getUserId(), e.getMessage(), rootCause(e));
        }
    }

    /**
     * 按用户与日期区间聚合桌面仪表盘统计（桌面端 WIP；无 token 列时返回 0）。
     *
     * @param userId 用户 ID
     * @param start  起始日（含）
     * @param end    结束日（含）
     * @return 聚合摘要
     */
    public StatsSummary statsByPeriod(String userId, LocalDate start, LocalDate end) {
        if (userId == null || userId.isBlank() || start == null || end == null) {
            return StatsSummary.empty();
        }
        try {
            LocalDateTime from = start.atStartOfDay();
            LocalDateTime to = end.plusDays(1).atStartOfDay();
            Integer requestCount = db.queryForObject("""
                    SELECT COUNT(*) FROM agent_trace_sessions
                    WHERE user_id = ? AND created_at >= ? AND created_at < ?
                    """, Integer.class, userId, from, to);
            Long totalLatency = db.queryForObject("""
                    SELECT COALESCE(SUM(total_latency_ms), 0) FROM agent_trace_sessions
                    WHERE user_id = ? AND created_at >= ? AND created_at < ?
                    """, Long.class, userId, from, to);
            // Handler 分组统计
            List<StatsSummary.HandlerBucket> handlerBuckets = db.query("""
                    SELECT COALESCE(handler, 'unknown') AS h,
                           COUNT(*) AS cnt,
                           COALESCE(AVG(total_latency_ms), 0) AS avg_ms
                    FROM agent_trace_sessions
                    WHERE user_id = ? AND created_at >= ? AND created_at < ?
                    GROUP BY handler ORDER BY cnt DESC
                    """,
                    (rs, n) -> new StatsSummary.HandlerBucket(
                            rs.getString("h"),
                            rs.getLong("cnt"),
                            rs.getDouble("avg_ms")),
                    userId, from, to);

            // Token 聚合：读 CLOB，Java 解析（避免 H2 JSON_VALUE 兼容问题）
            List<String> tokenJsons = db.queryForList("""
                    SELECT token_usage_json FROM agent_trace_sessions
                    WHERE user_id = ? AND token_usage_json IS NOT NULL
                    AND created_at >= ? AND created_at < ?
                    """, String.class, userId, from, to);
            long prompt = 0, completion = 0;
            for (String json : tokenJsons) {
                try {
                    JsonNode node = objectMapper.readTree(json);
                    prompt += node.path("prompt_tokens").asLong(0);
                    completion += node.path("completion_tokens").asLong(0);
                } catch (Exception ignored) {
                }
            }

            return new StatsSummary(
                    requestCount == null ? 0 : requestCount,
                    totalLatency == null ? 0L : totalLatency,
                    (int) prompt, (int) completion, (int) (prompt + completion),
                    handlerBuckets);
        } catch (Exception e) {
            log.warn("H2 统计查询失败 userId={}: {}", userId, e.getMessage());
            return StatsSummary.empty();
        }
    }

    /**
     * 桌面仪表盘统计摘要。
     */
    public record StatsSummary(
            int requestCount,
            long totalLatencyMs,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            List<HandlerBucket> byHandler) {

        public record HandlerBucket(String handler, long requests, double avgLatencyMs) {
            public String displayName() { return friendlyHandler(handler); }
        }

        public static StatsSummary empty() {
            return new StatsSummary(0, 0L, 0, 0, 0, List.of());
        }
    }

    /** 最近调用记录条目。 */
    public record TraceEntry(
            long id,
            String userMessage,
            String messageType,
            String handler,
            String status,
            long totalLatencyMs,
            String createdAt) {
        public String displayHandler() {
            return friendlyHandler(handler);
        }
    }

    public static String friendlyHandler(String handler) {
        if (handler == null) return "未知";
        return switch (handler) {
            case "chat" -> "闲聊";
            case "didi" -> "滴滴";
            case "travel" -> "出行";
            case "mcdonalds" -> "麦当劳";
            case "culture" -> "非遗";
            case "help" -> "帮助";
            case "status" -> "状态";
            case "version" -> "版本";
            case "memory_clear" -> "记忆清除";
            case "desktop_bind" -> "桌面绑定";
            default -> handler;
        };
    }

    /**
     * 查询用户最近 N 条调用记录。
     */
    public List<TraceEntry> recentTraces(String userId, int limit) {
        if (userId == null || userId.isBlank()) return List.of();
        try {
            return db.query("""
                    SELECT id, user_message, message_type, handler, status,
                           total_latency_ms,
                           TO_CHAR(created_at, 'YYYY-MM-DD HH24:MI:SS') AS created_at
                    FROM agent_trace_sessions
                    WHERE user_id = ?
                    ORDER BY created_at DESC
                    LIMIT ?
                    """,
                    (rs, n) -> new TraceEntry(
                            rs.getLong("id"),
                            rs.getString("user_message"),
                            rs.getString("message_type"),
                            rs.getString("handler"),
                            rs.getString("status"),
                            rs.getLong("total_latency_ms"),
                            rs.getString("created_at")),
                    userId, limit);
        } catch (Exception e) {
            log.warn("H2 最近记录查询失败 userId={}: {}", userId, e.getMessage());
            return List.of();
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
