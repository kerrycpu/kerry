package com.example.demo.controller;

import com.example.demo.desktop.DesktopBindService;
import com.example.demo.service.culture.CultureEdge;
import com.example.demo.service.culture.CultureGraphNotFoundException;
import com.example.demo.service.culture.CultureGraphService;
import com.example.demo.service.culture.CultureGraphUnavailableException;
import com.example.demo.service.culture.CultureGraphView;
import com.example.demo.service.culture.CultureNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面文化关系图只读视野接口。
 *
 * <p>鉴权与 {@link HeritageController} 相同：Bearer 经 {@link DesktopBindService} 解析绑定用户，
 * 未绑定或格式错误返回 401。未知父节点 404；图谱不可用 503。</p>
 */
@RestController
@RequestMapping("/api/desktop/culture-graph")
public class CultureGraphController {

    private final DesktopBindService bindService;
    private final CultureGraphService graph;

    /**
     * 注入绑定服务与图谱领域服务。
     *
     * @param bindService 桌面绑定令牌解析
     * @param graph       文化关系图服务
     */
    public CultureGraphController(DesktopBindService bindService, CultureGraphService graph) {
        this.bindService = bindService;
        this.graph = graph;
    }

    /**
     * 查询指定父节点与时间窗下的图谱视野。
     *
     * @param authorization Bearer 令牌；未绑定或格式错误时 401
     * @param parentId      当前父节点 id；空或省略表示世界层
     * @param timeFrom      可选时间窗起点年
     * @param timeTo        可选时间窗终点年
     * @return 200 视野 JSON；未知父节点 404；图谱不可用 503
     */
    @GetMapping
    public ResponseEntity<?> view(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(required = false) String parentId,
            @RequestParam(required = false) Integer timeFrom,
            @RequestParam(required = false) Integer timeTo) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return unauthorized();
        }
        String resolvedParent = blankToNull(parentId);
        try {
            return ResponseEntity.ok(toPayload(graph.view(resolvedParent, timeFrom, timeTo)));
        } catch (CultureGraphNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (CultureGraphUnavailableException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "图谱暂不可用"));
        }
    }

    private Optional<String> resolveUser(String authorization) {
        return extractBearerToken(authorization).flatMap(bindService::resolveToken);
    }

    private static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }

    private static ResponseEntity<Void> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    private static String blankToNull(String parentId) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        return parentId;
    }

    private static GraphPayload toPayload(CultureGraphView view) {
        return new GraphPayload(
                toParent(view.parent()),
                view.breadcrumbs(),
                view.nodes(),
                view.edges().stream().map(CultureGraphController::toEdge).toList());
    }

    private static ParentPayload toParent(CultureNode parent) {
        if (parent == null) {
            return null;
        }
        return new ParentPayload(parent.id(), parent.name(), parent.displayName());
    }

    private static EdgePayload toEdge(CultureGraphView.ViewEdge edge) {
        List<MemberPayload> members = edge.members().stream()
                .map(CultureGraphController::toMember)
                .toList();
        return new EdgePayload(edge.fromId(), edge.toId(), members.size(), members);
    }

    private static MemberPayload toMember(CultureEdge edge) {
        return new MemberPayload(
                edge.id(),
                edge.medium(),
                edge.timeLabel(),
                edge.confidence(),
                edge.sourceTitle(),
                edge.sourceUrl(),
                edge.sourceCite(),
                edge.note());
    }

    /**
     * 视野 HTTP 载荷，字段与设计文档 6.3 一致。
     *
     * @param parent      当前父节点；世界层为 {@code null}
     * @param breadcrumbs 从世界到当前层的路径
     * @param nodes       内部点与邻邦点
     * @param edges       汇总边，含 {@code memberCount}
     */
    public record GraphPayload(
            ParentPayload parent,
            List<CultureGraphView.Breadcrumb> breadcrumbs,
            List<CultureGraphView.ViewNode> nodes,
            List<EdgePayload> edges) {
    }

    /**
     * 当前视野父节点摘要。
     *
     * @param id          节点 id
     * @param name        规范名
     * @param displayName 显示名
     */
    public record ParentPayload(String id, String name, String displayName) {
    }

    /**
     * 视野汇总边。
     *
     * @param fromId      提升后的起点
     * @param toId        提升后的终点
     * @param memberCount 原始边条数
     * @param members     原始边摘要（含出处）
     */
    public record EdgePayload(String fromId, String toId, int memberCount, List<MemberPayload> members) {
    }

    /**
     * 汇总边中的一条原始传播边。
     *
     * @param id          边标识
     * @param medium      被传播物
     * @param timeLabel   给人看的时间
     * @param confidence  确定程度
     * @param sourceTitle 出处标题
     * @param sourceUrl   出处链接
     * @param sourceCite  文献信息
     * @param note        争议说明等
     */
    public record MemberPayload(
            long id,
            String medium,
            String timeLabel,
            String confidence,
            String sourceTitle,
            String sourceUrl,
            String sourceCite,
            String note) {
    }
}
