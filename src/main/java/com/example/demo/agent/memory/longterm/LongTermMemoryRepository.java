package com.example.demo.agent.memory.longterm;

import java.util.List;

/**
 * 长期记忆持久化：写入事实向量，并按语义相似度检索。
 */
public interface LongTermMemoryRepository {

    /**
     * 持久化一条用户长期记忆。
     *
     * @param userId    用户 ID
     * @param fact      事实文本
     * @param embedding 事实向量
     */
    void save(String userId, String fact, float[] embedding);

    /**
     * 按向量余弦距离检索与用户问题最相关的事实。
     *
     * @param userId          用户 ID
     * @param queryEmbedding  查询向量
     * @param limit           最多返回条数
     * @return 事实文本列表，按相关度降序
     */
    List<String> searchSimilar(String userId, float[] queryEmbedding, int limit);
}
