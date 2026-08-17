package com.example.demo.service.culture;

import java.util.List;

/**
 * 某一缩放层的只读视野：当前父节点、面包屑、可见点与汇总边。
 *
 * @param parent      当前父节点；世界层为 {@code null}
 * @param breadcrumbs 从世界到当前层的路径；世界层仅含「世界」
 * @param nodes       内部点与邻邦点
 * @param edges       提升并按端点汇总后的视野边
 */
public record CultureGraphView(
        CultureNode parent,
        List<Breadcrumb> breadcrumbs,
        List<ViewNode> nodes,
        List<ViewEdge> edges) {

    /**
     * 视野中的一个点。
     *
     * @param id          节点 id
     * @param displayName 当前层显示名
     * @param kind        类型
     * @param lng         布局经度
     * @param lat         布局纬度
     * @param hasChildren 是否存在以该点为父的子节点
     * @param external    是否为当前父之外的邻邦点
     */
    public record ViewNode(
            String id,
            String displayName,
            String kind,
            Double lng,
            Double lat,
            boolean hasChildren,
            boolean external) {
    }

    /**
     * 视野中的一条汇总边，{@code members} 挂原始具体边。
     *
     * @param fromId  提升后的起点
     * @param toId    提升后的终点
     * @param members 被汇总进来的原始边（含出处）
     */
    public record ViewEdge(String fromId, String toId, List<CultureEdge> members) {
    }

    /**
     * 面包屑中的一层。世界层 {@code id} 为 {@code null}。
     *
     * @param id          节点 id；世界为 {@code null}
     * @param displayName 显示名
     */
    public record Breadcrumb(String id, String displayName) {
    }
}
