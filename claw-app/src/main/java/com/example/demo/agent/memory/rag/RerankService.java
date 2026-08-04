package com.example.demo.agent.memory.rag;

import java.util.List;

/**
 * 重排序服务接口。
 *
 * <p>当前默认实现为直通（不做重排序），以后可替换为本地 BGE-Reranker 等专用精排模型。</p>
 */
public interface RerankService {

    /**
     * 对粗检索结果进行重排序。
     *
     * @param query  用户查询
     * @param chunks 粗检索候选列表
     * @param topK   返回条数
     * @return 精排后的结果（保持与输入相同的格式）
     */
    List<String> rerank(String query, List<String> chunks, int topK);

    /**
     * 直通实现：不做重排序，直接取前 topK 条。
     */
    static RerankService passthrough() {
        return (query, chunks, topK) -> {
            if (chunks.size() <= topK) {
                return chunks;
            }
            return chunks.subList(0, topK);
        };
    }
}
