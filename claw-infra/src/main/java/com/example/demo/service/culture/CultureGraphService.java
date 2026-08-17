package com.example.demo.service.culture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.example.demo.service.culture.CultureGraphView.Breadcrumb;
import static com.example.demo.service.culture.CultureGraphView.ViewEdge;
import static com.example.demo.service.culture.CultureGraphView.ViewNode;

/**
 * 文化关系图领域服务：出处校验、父链环检测、层级提升汇总、按文本找边。
 *
 * <p>{@code new CultureGraphService(store)} 视为可用，供单测使用。
 * 生产装配传入 {@code available=false} 时，读写作图接口抛 {@link CultureGraphUnavailableException}。</p>
 */
public class CultureGraphService {

    private static final Set<String> ALLOWED_CONFIDENCE = Set.of("certain", "likely", "disputed");

    private final CultureGraphStore store;
    private final boolean available;

    /**
     * 以可用状态构造（单测与 Task 1 默认）。
     *
     * @param store 点边仓储
     */
    public CultureGraphService(CultureGraphStore store) {
        this(store, true);
    }

    /**
     * 指定可用性构造。
     *
     * @param store     点边仓储
     * @param available 图谱是否对外可用
     */
    public CultureGraphService(CultureGraphStore store, boolean available) {
        this.store = store;
        this.available = available;
    }

    /**
     * 图谱当前是否可用。{@code new CultureGraphService(store)} 默认为 {@code true}。
     *
     * @return 可用则为 {@code true}
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * 校验后写入或覆盖节点。
     *
     * @param node 待写入节点
     * @throws IllegalArgumentException 父节点指向自身或形成环
     * @throws CultureGraphUnavailableException 图谱当前不可用
     */
    public void upsertNode(CultureNode node) {
        requireAvailable();
        validateNode(node);
        store.upsertNode(node);
    }

    /**
     * 校验出处与置信度后插入边。
     *
     * @param edge 待插入边
     * @return 仓储分配的边 id
     * @throws IllegalArgumentException 缺出处、自环或非法置信度
     * @throws CultureGraphUnavailableException 图谱当前不可用
     */
    public long insertEdge(CultureEdge edge) {
        requireAvailable();
        validateEdge(edge);
        return store.insertEdge(edge);
    }

    /**
     * 计算某一层的视野：内部点、邻邦点与提升后的汇总边。
     *
     * @param parentId 当前父节点 id；{@code null} 表示世界层
     * @param timeFrom 时间窗起始年；两端都空则不过滤
     * @param timeTo   时间窗结束年；两端都空则不过滤
     * @return 该层视野
     * @throws CultureGraphNotFoundException {@code parentId} 非空但节点不存在
     * @throws CultureGraphUnavailableException 图谱当前不可用
     */
    public CultureGraphView view(String parentId, Integer timeFrom, Integer timeTo) {
        requireAvailable();
        CultureNode parent = null;
        if (parentId != null) {
            parent = store.findNode(parentId)
                    .orElseThrow(() -> new CultureGraphNotFoundException(parentId));
        }

        List<CultureNode> allNodes = store.listNodes();
        List<CultureNode> visibleInternal = allNodes.stream()
                .filter(node -> Objects.equals(node.parentId(), parentId))
                .toList();
        Set<String> internalIds = new LinkedHashSet<>();
        for (CultureNode node : visibleInternal) {
            internalIds.add(node.id());
        }

        Map<String, List<CultureEdge>> grouped = new LinkedHashMap<>();
        for (CultureEdge edge : store.listEdges()) {
            if (!edgeVisibleInWindow(edge, timeFrom, timeTo)) {
                continue;
            }
            String fromView = liftToView(edge.fromId(), parentId);
            String toView = liftToView(edge.toId(), parentId);
            if (fromView == null || toView == null || fromView.equals(toView)) {
                continue;
            }
            String key = fromView + '\0' + toView;
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(edge);
        }

        List<ViewEdge> viewEdges = new ArrayList<>();
        Set<String> nodeIds = new LinkedHashSet<>(internalIds);
        for (Map.Entry<String, List<CultureEdge>> entry : grouped.entrySet()) {
            int split = entry.getKey().indexOf('\0');
            String fromId = entry.getKey().substring(0, split);
            String toId = entry.getKey().substring(split + 1);
            viewEdges.add(new ViewEdge(fromId, toId, List.copyOf(entry.getValue())));
            nodeIds.add(fromId);
            nodeIds.add(toId);
        }

        Set<String> parentIds = new HashSet<>();
        for (CultureNode node : allNodes) {
            if (node.parentId() != null) {
                parentIds.add(node.parentId());
            }
        }

        List<ViewNode> viewNodes = new ArrayList<>();
        for (String id : nodeIds) {
            CultureNode node = store.findNode(id).orElse(null);
            if (node == null) {
                continue;
            }
            viewNodes.add(new ViewNode(
                    node.id(),
                    node.displayName(),
                    node.kind(),
                    node.lng(),
                    node.lat(),
                    parentIds.contains(node.id()),
                    !internalIds.contains(id)));
        }

        return new CultureGraphView(parent, breadcrumbs(parent), viewNodes, viewEdges);
    }

    /**
     * 按用户文本命中节点，返回相关原始边。
     *
     * <p>消息包含某点 {@code name} 或 {@code displayName} 则命中该点，
     * 并扩展其后代。提到两个及以上点时，只返回两端都在森林内的边
     * （「中国怎么影响日本」不会带上印度→藏）。只提到一个点时，
     * 返回至少一端在森林内的边（「佛教怎么传到藏区」能命中印度→藏）。</p>
     *
     * @param message 用户原话
     * @return 命中的原始边，保持入库顺序
     * @throws CultureGraphUnavailableException 图谱当前不可用
     */
    public List<CultureEdge> findEdgesMentionedIn(String message) {
        requireAvailable();
        if (message == null || message.isBlank()) {
            return List.of();
        }
        Set<String> hits = new HashSet<>();
        for (CultureNode node : store.listNodes()) {
            if (mentions(message, node.name()) || mentions(message, node.displayName())) {
                hits.add(node.id());
            }
        }
        if (hits.isEmpty()) {
            return List.of();
        }
        Set<String> forest = expandWithDescendants(hits);
        boolean requireBothEnds = hits.size() >= 2;
        List<CultureEdge> matched = new ArrayList<>();
        for (CultureEdge edge : store.listEdges()) {
            boolean fromHit = forest.contains(edge.fromId());
            boolean toHit = forest.contains(edge.toId());
            if (requireBothEnds ? (fromHit && toHit) : (fromHit || toHit)) {
                matched.add(edge);
            }
        }
        return matched;
    }

    private void requireAvailable() {
        if (!available) {
            throw new CultureGraphUnavailableException("图谱暂不可用");
        }
    }

    private void validateNode(CultureNode node) {
        if (node.parentId() != null && node.parentId().equals(node.id())) {
            throw new IllegalArgumentException("父节点不能指向自身");
        }
        String current = node.parentId();
        Set<String> seen = new HashSet<>();
        seen.add(node.id());
        while (current != null) {
            if (!seen.add(current)) {
                throw new IllegalArgumentException("父节点不能成环");
            }
            current = store.findNode(current).map(CultureNode::parentId).orElse(null);
        }
    }

    private void validateEdge(CultureEdge edge) {
        if (isBlank(edge.sourceTitle()) || (isBlank(edge.sourceUrl()) && isBlank(edge.sourceCite()))) {
            throw new IllegalArgumentException("边必须有出处");
        }
        if (edge.fromId() != null && edge.fromId().equals(edge.toId())) {
            throw new IllegalArgumentException("边的两端不能相同");
        }
        if (edge.confidence() == null || !ALLOWED_CONFIDENCE.contains(edge.confidence())) {
            throw new IllegalArgumentException("confidence 只允许 certain/likely/disputed");
        }
    }

    /**
     * 查询窗为空则保留；边两端年份都空则保留；否则与闭区间有重叠才保留。空端视为开区间。
     */
    private static boolean edgeVisibleInWindow(CultureEdge edge, Integer queryFrom, Integer queryTo) {
        if (queryFrom == null && queryTo == null) {
            return true;
        }
        if (edge.timeFrom() == null && edge.timeTo() == null) {
            return true;
        }
        long edgeStart = edge.timeFrom() != null ? edge.timeFrom() : Long.MIN_VALUE;
        long edgeEnd = edge.timeTo() != null ? edge.timeTo() : Long.MAX_VALUE;
        long windowStart = queryFrom != null ? queryFrom : Long.MIN_VALUE;
        long windowEnd = queryTo != null ? queryTo : Long.MAX_VALUE;
        return edgeStart <= windowEnd && windowStart <= edgeEnd;
    }

    /**
     * 当前父的后代升到其直接子节点；否则升到世界层祖先。
     */
    private String liftToView(String nodeId, String currentParentId) {
        CultureNode node = store.findNode(nodeId).orElse(null);
        if (node == null) {
            return null;
        }
        if (isUnderParent(node, currentParentId)) {
            CultureNode current = node;
            while (current.parentId() != null && !Objects.equals(current.parentId(), currentParentId)) {
                CultureNode parent = store.findNode(current.parentId()).orElse(null);
                if (parent == null) {
                    break;
                }
                current = parent;
            }
            return current.id();
        }
        CultureNode current = node;
        while (current.parentId() != null) {
            CultureNode parent = store.findNode(current.parentId()).orElse(null);
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return current.id();
    }

    private boolean isUnderParent(CultureNode node, String currentParentId) {
        if (currentParentId == null) {
            return true;
        }
        CultureNode current = node;
        Set<String> seen = new HashSet<>();
        while (current != null && seen.add(current.id())) {
            if (currentParentId.equals(current.parentId())) {
                return true;
            }
            if (currentParentId.equals(current.id())) {
                return false;
            }
            current = current.parentId() == null ? null : store.findNode(current.parentId()).orElse(null);
        }
        return false;
    }

    private List<Breadcrumb> breadcrumbs(CultureNode parent) {
        List<Breadcrumb> crumbs = new ArrayList<>();
        crumbs.add(new Breadcrumb(null, "世界"));
        if (parent == null) {
            return crumbs;
        }
        List<CultureNode> chain = new ArrayList<>();
        CultureNode current = parent;
        Set<String> seen = new HashSet<>();
        while (current != null && seen.add(current.id())) {
            chain.add(current);
            current = current.parentId() == null ? null : store.findNode(current.parentId()).orElse(null);
        }
        for (int i = chain.size() - 1; i >= 0; i--) {
            CultureNode node = chain.get(i);
            crumbs.add(new Breadcrumb(node.id(), node.displayName()));
        }
        return crumbs;
    }

    private Set<String> expandWithDescendants(Set<String> hits) {
        Set<String> forest = new HashSet<>(hits);
        boolean grew;
        do {
            grew = false;
            for (CultureNode node : store.listNodes()) {
                if (node.parentId() != null && forest.contains(node.parentId()) && forest.add(node.id())) {
                    grew = true;
                }
            }
        } while (grew);
        return forest;
    }

    private static boolean mentions(String message, String text) {
        return text != null && !text.isBlank() && message.contains(text);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
