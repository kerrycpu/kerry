package com.example.demo.service.culture;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 用 {@link LinkedHashMap} 保存点与边的内存仓储，供单测与汇总算法使用。
 *
 * <p>不注册为 Spring Bean，避免生产误用空内存图冒充已配置库。</p>
 */
public class InMemoryCultureGraphStore implements CultureGraphStore {

    private final Map<String, CultureNode> nodes = new LinkedHashMap<>();
    private final Map<Long, CultureEdge> edges = new LinkedHashMap<>();
    private final AtomicLong nextEdgeId = new AtomicLong(1);

    /**
     * {@inheritDoc}
     */
    @Override
    public void upsertNode(CultureNode node) {
        nodes.put(node.id(), node);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long insertEdge(CultureEdge edge) {
        long id = nextEdgeId.getAndIncrement();
        CultureEdge stored = new CultureEdge(
                id,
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
        edges.put(id, stored);
        return id;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CultureNode> listNodes() {
        return List.copyOf(nodes.values());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CultureEdge> listEdges() {
        return List.copyOf(edges.values());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<CultureNode> findNode(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(nodes.get(id));
    }
}
