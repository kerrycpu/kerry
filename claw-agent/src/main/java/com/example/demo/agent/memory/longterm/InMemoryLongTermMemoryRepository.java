package com.example.demo.agent.memory.longterm;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 进程内长期记忆，供单元测试使用（余弦相似度检索）。
 */
public final class InMemoryLongTermMemoryRepository implements LongTermMemoryRepository {

    private final List<Entry> store = new CopyOnWriteArrayList<>();
    private final AtomicLong idSeq = new AtomicLong(1);

    @Override
    public void save(String userId, String fact, float[] embedding, String type) {
        store.add(new Entry(idSeq.getAndIncrement(), userId, fact, embedding, type, System.currentTimeMillis()));
    }

    @Override
    public List<String> searchSimilar(String userId, float[] queryEmbedding, int limit) {
        return searchSimilarByType(userId, queryEmbedding, limit, null);
    }

    @Override
    public List<String> searchSimilarByType(String userId, float[] queryEmbedding, int limit, String type) {
        return store.stream()
                .filter(entry -> entry.userId.equals(userId))
                .filter(entry -> type == null || type.equals(entry.type))
                .sorted(Comparator.comparingDouble(entry -> -cosineSimilarity(queryEmbedding, entry.embedding)))
                .limit(Math.max(limit, 1))
                .map(entry -> entry.fact)
                .toList();
    }

    @Override
    public int deleteByUserId(String userId) {
        int before = store.size();
        store.removeIf(entry -> entry.userId.equals(userId));
        return before - store.size();
    }

    @Override
    public int deleteByUserIdAndType(String userId, String type) {
        int before = store.size();
        store.removeIf(entry -> entry.userId.equals(userId) && type.equals(entry.type));
        return before - store.size();
    }

    @Override
    public List<MemoryEntry> listByUser(String userId, int offset, int limit) {
        return store.stream()
                .filter(entry -> entry.userId.equals(userId))
                .sorted(Comparator.comparingLong(Entry::id).reversed())
                .skip(Math.max(offset, 0))
                .limit(Math.max(limit, 1))
                .map(entry -> new MemoryEntry(entry.id, entry.fact, entry.type, entry.createdAt))
                .toList();
    }

    @Override
    public int countByUser(String userId) {
        return (int) store.stream().filter(entry -> entry.userId.equals(userId)).count();
    }

    @Override
    public boolean updateById(String userId, long id, String newFact) {
        for (int i = 0; i < store.size(); i++) {
            Entry e = store.get(i);
            if (e.id == id && e.userId.equals(userId)) {
                store.set(i, new Entry(e.id, e.userId, newFact, e.embedding, e.type, e.createdAt));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean deleteById(String userId, long id) {
        return store.removeIf(entry -> entry.id == id && entry.userId.equals(userId));
    }

    private static double cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length) {
            return -1;
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private record Entry(long id, String userId, String fact, float[] embedding, String type, long createdAt) {}
}
