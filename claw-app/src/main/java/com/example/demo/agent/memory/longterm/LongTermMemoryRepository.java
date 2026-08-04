package com.example.demo.agent.memory.longterm;

import java.util.List;

/**
 * 长期记忆持久化：写入事实向量，并按语义相似度检索。
 */
public interface LongTermMemoryRepository {

    /**
     * 持久化一条用户长期记忆（默认 type=profile）。
     *
     * @param userId    用户 ID
     * @param fact      事实文本
     * @param embedding 事实向量
     */
    default void save(String userId, String fact, float[] embedding) {
        save(userId, fact, embedding, "profile");
    }

    /**
     * 持久化一条用户长期记忆。
     *
     * @param userId    用户 ID
     * @param fact      事实文本
     * @param embedding 事实向量
     * @param type      记忆类型（如 profile、workflow）
     */
    void save(String userId, String fact, float[] embedding, String type);

    /**
     * 按向量余弦距离检索与用户问题最相关的事实。
     *
     * @param userId          用户 ID
     * @param queryEmbedding  查询向量
     * @param limit           最多返回条数
     * @return 事实文本列表，按相关度降序
     */
    List<String> searchSimilar(String userId, float[] queryEmbedding, int limit);

    /**
     * 按类型过滤的语义相似检索。
     *
     * @param userId         用户 ID
     * @param queryEmbedding 查询向量
     * @param limit          最多返回条数
     * @param type           记忆类型
     * @return 事实文本列表，按相关度降序
     */
    List<String> searchSimilarByType(String userId, float[] queryEmbedding, int limit, String type);

    /**
     * 删除指定用户的全部长期记忆。
     *
     * @param userId 用户 ID
     * @return 删除条数
     */
    int deleteByUserId(String userId);

    /**
     * 删除指定用户某类型的长期记忆。
     *
     * @param userId 用户 ID
     * @param type   记忆类型（如 workflow、profile）
     * @return 删除条数
     */
    int deleteByUserIdAndType(String userId, String type);
}
