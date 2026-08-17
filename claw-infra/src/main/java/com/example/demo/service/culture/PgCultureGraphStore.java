package com.example.demo.service.culture;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.util.StreamUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * 文化关系图的 PostgreSQL 仓储，复用 {@code longTermJdbcTemplate}。
 *
 * <p>启动时执行 {@code schema-culture-graph.sql}；连接失败只记日志，不阻断应用启动。</p>
 */
@Slf4j
public class PgCultureGraphStore implements CultureGraphStore {

    private static final RowMapper<CultureNode> NODE_MAPPER = (rs, rowNum) -> new CultureNode(
            rs.getString("id"),
            rs.getString("parent_id"),
            rs.getString("kind"),
            rs.getString("name"),
            rs.getString("display_name"),
            rs.getString("wikidata_id"),
            nullableInt(rs, "exist_from"),
            nullableInt(rs, "exist_to"),
            nullableDouble(rs, "lng"),
            nullableDouble(rs, "lat"));

    private static final RowMapper<CultureEdge> EDGE_MAPPER = (rs, rowNum) -> new CultureEdge(
            rs.getLong("id"),
            rs.getString("from_id"),
            rs.getString("to_id"),
            rs.getString("medium"),
            nullableInt(rs, "time_from"),
            nullableInt(rs, "time_to"),
            rs.getString("time_label"),
            rs.getString("confidence"),
            rs.getString("source_title"),
            rs.getString("source_url"),
            rs.getString("source_cite"),
            rs.getString("note"));

    private static final String NODE_COLUMNS = """
            id, parent_id, kind, name, display_name, wikidata_id,
            exist_from, exist_to, lng, lat
            """;

    private final JdbcTemplate jdbc;
    private volatile boolean available;

    /**
     * 用长期记忆数据源上的 JDBC 模板构造仓储。
     *
     * @param jdbc PostgreSQL {@link JdbcTemplate}，通常为 {@code longTermJdbcTemplate}
     */
    public PgCultureGraphStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 读取并执行建表与种子脚本；失败只打错误日志，不向外抛出。
     */
    @PostConstruct
    public void initSchema() {
        try (InputStream in = new ClassPathResource("schema-culture-graph.sql").getInputStream()) {
            String sql = StreamUtils.copyToString(in, StandardCharsets.UTF_8);
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    jdbc.execute(trimmed);
                }
            }
            available = true;
            log.info("文化关系图表结构初始化完成");
        } catch (Exception e) {
            available = false;
            log.error("文化关系图表结构初始化失败: {}", e.getMessage());
        }
    }

    /**
     * 建表与种子是否已成功执行。
     *
     * @return 初始化成功则为 {@code true}
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void upsertNode(CultureNode node) {
        jdbc.update("""
                INSERT INTO culture_nodes (
                    id, parent_id, kind, name, display_name, wikidata_id,
                    exist_from, exist_to, lng, lat)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    parent_id = EXCLUDED.parent_id,
                    kind = EXCLUDED.kind,
                    name = EXCLUDED.name,
                    display_name = EXCLUDED.display_name,
                    wikidata_id = EXCLUDED.wikidata_id,
                    exist_from = EXCLUDED.exist_from,
                    exist_to = EXCLUDED.exist_to,
                    lng = EXCLUDED.lng,
                    lat = EXCLUDED.lat
                """,
                node.id(),
                node.parentId(),
                node.kind(),
                node.name(),
                node.displayName(),
                node.wikidataId(),
                node.existFrom(),
                node.existTo(),
                node.lng(),
                node.lat());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long insertEdge(CultureEdge edge) {
        Long id = jdbc.queryForObject("""
                INSERT INTO culture_edges (
                    from_id, to_id, medium, time_from, time_to, time_label,
                    confidence, source_title, source_url, source_cite, note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                edge.fromId(),
                edge.toId(),
                edge.medium(),
                edge.timeFrom(),
                edge.timeTo(),
                edge.timeLabel(),
                edge.confidence(),
                edge.sourceTitle(),
                edge.sourceUrl(),
                edge.sourceCite(),
                edge.note());
        if (id != null) {
            return id;
        }
        Long max = jdbc.queryForObject("SELECT MAX(id) FROM culture_edges", Long.class);
        return max == null ? 0L : max;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CultureNode> listNodes() {
        try {
            return jdbc.query(
                    "SELECT " + NODE_COLUMNS + " FROM culture_nodes ORDER BY created_at ASC, id ASC",
                    NODE_MAPPER);
        } catch (DataAccessResourceFailureException e) {
            return markUnavailableAndEmpty("查询文化图节点失败", e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CultureEdge> listEdges() {
        try {
            return jdbc.query("""
                    SELECT id, from_id, to_id, medium, time_from, time_to, time_label,
                           confidence, source_title, source_url, source_cite, note
                    FROM culture_edges
                    ORDER BY created_at ASC, id ASC
                    """,
                    EDGE_MAPPER);
        } catch (DataAccessResourceFailureException e) {
            return markUnavailableAndEmpty("查询文化图边失败", e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<CultureNode> findNode(String id) {
        if (id == null) {
            return Optional.empty();
        }
        try {
            List<CultureNode> found = jdbc.query(
                    "SELECT " + NODE_COLUMNS + " FROM culture_nodes WHERE id = ?",
                    NODE_MAPPER,
                    id);
            return found.stream().findFirst();
        } catch (DataAccessResourceFailureException e) {
            markUnavailableAndEmpty("查询文化图节点失败", e);
            return Optional.empty();
        }
    }

    private <T> List<T> markUnavailableAndEmpty(String message, DataAccessResourceFailureException e) {
        available = false;
        log.error("{}: {}", message, e.getMessage());
        return List.of();
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
