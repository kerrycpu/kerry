package com.example.demo.agent.memory.rag;

import com.example.demo.agent.memory.longterm.EmbeddingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * RAG 知识库门面：文档入库 + 语义检索。
 *
 * <p>写入流：文件 → {@link DocumentParserService} 解析分块 → {@link EmbeddingService} 向量化 → {@link KnowledgeRepository} 入库</p>
 * <p>检索流：查询 → {@link EmbeddingService} 向量化 → {@link KnowledgeRepository} 语义检索 → {@link RerankService} 精排 → 输出</p>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "agent.rag.enabled", havingValue = "true")
public class KnowledgeBaseService {

    private final DocumentParserService documentParser;
    private final EmbeddingService embeddingService;
    private final KnowledgeRepository knowledgeRepository;
    private final RerankService rerankService;
    private final int maxResults;

    public KnowledgeBaseService(
            DocumentParserService documentParser,
            EmbeddingService embeddingService,
            KnowledgeRepository knowledgeRepository,
            @Value("${agent.rag.retrieval.max-results:8}") int maxResults) {
        this.documentParser = documentParser;
        this.embeddingService = embeddingService;
        this.knowledgeRepository = knowledgeRepository;
        this.rerankService = RerankService.passthrough(); // 暂不做精排，以后可注入
        this.maxResults = Math.max(maxResults, 1);
    }

    /**
     * 文档入库：解析 → 分块 → 向量化 → 存储。
     *
     * @param fileName  文件名
     * @param fileBytes 文件二进制
     * @param userId    上传用户（null = 全局知识库）
     * @return 入库的 chunk 数量；失败时返回 0
     */
    public int ingest(String fileName, byte[] fileBytes, String userId) {
        List<String> chunks = documentParser.parseAndChunk(fileName, fileBytes);
        if (chunks.isEmpty()) {
            return 0;
        }

        String docId = UUID.randomUUID().toString();
        List<KnowledgeChunk> chunkRecords = new ArrayList<>();

        for (int i = 0; i < chunks.size(); i++) {
            Optional<float[]> embedding = embeddingService.embed(chunks.get(i));
            if (embedding.isPresent()) {
                chunkRecords.add(new KnowledgeChunk(
                        docId, fileName, i, chunks.get(i), embedding.get(), userId));
            } else {
                log.warn("文档 {} 第 {} 块向量化失败，跳过", fileName, i);
            }
        }

        if (chunkRecords.isEmpty()) {
            log.error("文档 {} 所有分块向量化均失败", fileName);
            return 0;
        }

        knowledgeRepository.batchInsert(chunkRecords);
        log.info("文档入库完成: {} docId={} chunks={}/{}",
                fileName, docId, chunkRecords.size(), chunks.size());
        return chunkRecords.size();
    }

    /**
     * 语义检索：按用户查询向量搜索相关知识块。
     *
     * @param userId 用户 ID（null = 仅全局知识库）
     * @param query  查询文本
     * @return 相关文档片段，用分隔线连接；无结果时返回空字符串
     */
    public String retrieve(String userId, String query) {
        if (query == null || query.isBlank()) {
            log.debug("RAG 检索跳过：query 为空");
            return "";
        }

        Optional<float[]> embedding = embeddingService.embed(query);
        if (embedding.isEmpty()) {
            log.info("RAG 检索：Embedding 失败，跳过知识库 userId={} query={}", userId, query);
            return "";
        }

        // 粗检索：多取一些候选
        List<String> candidates = knowledgeRepository.searchSimilar(
                userId, embedding.get(), maxResults * 2);

        if (candidates.isEmpty()) {
            log.info("RAG 检索：无匹配结果 userId={} query={}", userId, query);
            return "";
        }

        // 精排（当前为直通）
        List<String> ranked = rerankService.rerank(query, candidates, maxResults);

        log.info("RAG 检索：命中 {} 条 userId={} query={}", ranked.size(), userId,
                query.length() > 50 ? query.substring(0, 50) + "..." : query);
        return formatContext(ranked);
    }

    /**
     * 删除指定文档的所有分块。
     *
     * @param docId 文档 ID
     * @return 是否删除成功
     */
    public boolean delete(String docId) {
        return knowledgeRepository.deleteByDocId(docId);
    }

    /**
     * 删除指定用户的全部知识库分块。
     *
     * @param userId 用户 ID
     * @return 删除条数
     */
    public int deleteByUserId(String userId) {
        return knowledgeRepository.deleteByUserId(userId);
    }

    /**
     * 列出所有已上传文档。
     *
     * @return 文档摘要列表
     */
    public List<KnowledgeRepository.DocInfo> listDocs() {
        return knowledgeRepository.listDocs();
    }

    private String formatContext(List<String> chunks) {
        if (chunks.isEmpty()) {
            return "";
        }
        return String.join("\n---\n", chunks);
    }
}
