package com.example.demo.service.culture;

import java.util.List;
import java.util.Optional;

/**
 * 文化关系图的读写仓储。内存实现供汇总算法与单测使用。
 */
public interface CultureGraphStore {

    /**
     * 按 id 插入或覆盖一个节点。
     *
     * @param node 要保存的节点
     */
    void upsertNode(CultureNode node);

    /**
     * 插入一条边并分配自增 id。
     *
     * @param edge 待插入的边（id 由仓储分配）
     * @return 分配后的边 id
     */
    long insertEdge(CultureEdge edge);

    /**
     * 按插入顺序返回全部节点。
     *
     * @return 节点列表（副本）
     */
    List<CultureNode> listNodes();

    /**
     * 按插入顺序返回全部边。
     *
     * @return 边列表（副本）
     */
    List<CultureEdge> listEdges();

    /**
     * 按 id 查找节点。
     *
     * @param id 节点 id
     * @return 找到的节点；不存在则为空
     */
    Optional<CultureNode> findNode(String id);
}
