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

    /**
     * 分页列出用户长期记忆（供桌面管理）。
     *
     * @param userId 用户 ID
     * @param offset 偏移
     * @param limit  条数上限
     * @return 记忆条目
     */
    default List<MemoryEntry> listByUser(String userId, int offset, int limit) {
        return List.of();
    }

    /**
     * 统计用户长期记忆条数。
     *
     * @param userId 用户 ID
     * @return 条数
     */
    default int countByUser(String userId) {
        return 0;
    }

    /**
     * 按主键删除一条记忆（校验归属用户）。
     *
     * @param userId 用户 ID
     * @param id     记忆主键
     * @return true 已删除
     */
    default boolean deleteById(String userId, long id) {
        return false;
    }

    /** 修改记忆事实文本（校验归属用户）。 */
    default boolean updateById(String userId, long id, String newFact) {
        return false;
    }

    /**
     * 长期记忆条目（桌面列表）。
     *
     * @param id        主键
     * @param fact      事实文本
     * @param type      类型
     * @param createdAt 创建时间（epoch millis）；未知时为 0
     */
    record MemoryEntry(long id, String fact, String type, long createdAt) {
    }
}
