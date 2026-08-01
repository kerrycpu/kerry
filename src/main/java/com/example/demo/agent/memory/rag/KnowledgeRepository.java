package com.example.demo.agent.memory.rag;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StreamUtils;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识库分块 pgvector 存储（复用 PostgreSQL 长期记忆数据源）。
 */
@Slf4j
@Repository
@ConditionalOnProperty(name = "agent.rag.enabled", havingValue = "true")
public class KnowledgeRepository {

    private final JdbcTemplate jdbc;

    public KnowledgeRepository(@Qualifier("longTermJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 启动时初始化 knowledge_chunks 表结构。
     */
    @PostConstruct
    void initSchema() {
        try {
            String sql = StreamUtils.copyToString(
                    new ClassPathResource("schema-knowledge.sql").getInputStream(),
                    StandardCharsets.UTF_8);
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    jdbc.execute(trimmed);
                }
            }
            log.info("知识库表结构初始化完成");
        } catch (Exception e) {
            log.error("知识库表结构初始化失败: {}", e.getMessage());
        }
    }

    /**
     * 批量写入分块。
     *
     * @param chunks 分块列表（含向量）
     */
    public void batchInsert(List<KnowledgeChunk> chunks) {
        try {
            String sql = """
                    INSERT INTO knowledge_chunks (doc_id, doc_name, chunk_index, content, embedding, user_id)
                    VALUES (?, ?, ?, ?, ?::vector, ?)
                    """;
            for (KnowledgeChunk chunk : chunks) {
                jdbc.update(sql,
                        chunk.docId(),
                        chunk.docName(),
                        chunk.chunkIndex(),
                        chunk.content(),
                        toVectorLiteral(chunk.embedding()),
                        chunk.userId());
            }
            log.info("知识库写入 {} 条分块", chunks.size());
        } catch (Exception e) {
            log.error("知识库批量写入失败: {}", e.getMessage());
        }
    }

    /**
     * 语义检索：按查询向量搜索最相似的 chunk。
     *
     * @param userId         用户 ID（null = 全局知识库，不按用户过滤）
     * @param queryEmbedding 查询向量
     * @param limit          返回上限
     * @return 相似分块内容列表，按相关度降序；每个元素格式为 "文档《xxx》：content"
     */
    public List<String> searchSimilar(String userId, float[] queryEmbedding, int limit) {
        try {
            String sql;
            Object[] params;
            if (userId == null || userId.isBlank()) {
                // 全局知识库：只查 user_id IS NULL 的公共文档
                sql = """
                        SELECT doc_name, content FROM knowledge_chunks
                        WHERE user_id IS NULL
                        ORDER BY embedding <=> ?::vector
                        LIMIT ?
                        """;
                params = new Object[]{toVectorLiteral(queryEmbedding), Math.max(limit, 1)};
            } else {
                // 用户私有 + 全局：查 user_id = ? 或 user_id IS NULL
                sql = """
                        SELECT doc_name, content FROM knowledge_chunks
                        WHERE user_id = ? OR user_id IS NULL
                        ORDER BY embedding <=> ?::vector
                        LIMIT ?
                        """;
                params = new Object[]{userId, toVectorLiteral(queryEmbedding), Math.max(limit, 1)};
            }
            return jdbc.query(sql,
                    (rs, rowNum) -> {
                        String docName = rs.getString("doc_name");
                        String content = rs.getString("content");
                        return "文档《" + docName + "》：\n" + content;
                    },
                    params);
        } catch (Exception e) {
            log.error("知识库检索失败: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 删除指定文档的所有分块。
     *
     * @param docId 文档 ID
     * @return 是否删除成功
     */
    public boolean deleteByDocId(String docId) {
        try {
            int deleted = jdbc.update("DELETE FROM knowledge_chunks WHERE doc_id = ?", docId);
            log.info("知识库删除文档 {}，共 {} 条分块", docId, deleted);
            return true;
        } catch (Exception e) {
            log.error("知识库删除文档失败 docId={}: {}", docId, e.getMessage());
            return false;
        }
    }

    /**
     * 删除指定用户的全部知识库分块。
     *
     * @param userId 用户 ID
     * @return 删除条数
     */
    public int deleteByUserId(String userId) {
        try {
            int deleted = jdbc.update("DELETE FROM knowledge_chunks WHERE user_id = ?", userId);
            log.info("知识库删除用户 {} 共 {} 条分块", userId, deleted);
            return deleted;
        } catch (Exception e) {
            log.error("知识库删除用户失败 userId={}: {}", userId, e.getMessage());
            return 0;
        }
    }

    /**
     * 列出所有已上传文档（去重，含 ID）。
     *
     * @return 文档摘要列表
     */
    public List<DocInfo> listDocs() {
        try {
            return jdbc.query(
                    "SELECT doc_id, doc_name FROM knowledge_chunks GROUP BY doc_id, doc_name ORDER BY doc_name",
                    (rs, rowNum) -> new DocInfo(
                            rs.getString("doc_id"),
                            rs.getString("doc_name")));
        } catch (Exception e) {
            log.error("知识库文档列表查询失败: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 文档摘要。
     */
    public record DocInfo(String docId, String docName) {}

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
