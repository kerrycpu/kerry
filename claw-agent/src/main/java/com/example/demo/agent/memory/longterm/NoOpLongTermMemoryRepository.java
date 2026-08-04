package com.example.demo.agent.memory.longterm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 长期记忆未启用时的空实现。
 */
@Repository
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "false", matchIfMissing = true)
public class NoOpLongTermMemoryRepository implements LongTermMemoryRepository {

    @Override
    public void save(String userId, String fact, float[] embedding, String type) {
    }

    @Override
    public List<String> searchSimilar(String userId, float[] queryEmbedding, int limit) {
        return List.of();
    }

    @Override
    public List<String> searchSimilarByType(String userId, float[] queryEmbedding, int limit, String type) {
        return List.of();
    }

    @Override
    public int deleteByUserId(String userId) {
        return 0;
    }

    @Override
    public int deleteByUserIdAndType(String userId, String type) {
        return 0;
    }
}
