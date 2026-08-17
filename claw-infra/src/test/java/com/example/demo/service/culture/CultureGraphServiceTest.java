package com.example.demo.service.culture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CultureGraphServiceTest {

    private CultureGraphService graph;

    @BeforeEach
    void setUp() {
        InMemoryCultureGraphStore store = new InMemoryCultureGraphStore();
        graph = new CultureGraphService(store);
        store.upsertNode(sphere("zhonghua", "中华文明", "中国", 105, 35));
        store.upsertNode(sphere("japan", "日本文化", "日本", 138, 36));
        store.upsertNode(sphere("india", "印度文明", "印度", 78, 22));
        store.upsertNode(region("huaxia", "zhonghua", "华夏", 113, 34));
        store.upsertNode(region("tibet", "zhonghua", "藏", 90, 30));
        store.upsertNode(region("mongolia", "zhonghua", "蒙古", 103, 44));
        store.upsertNode(region("western-regions", "zhonghua", "西域", 84, 41));
        store.insertEdge(edge(1, "huaxia", "japan", "汉字", 400, 900, "5–9 世纪",
                "certain", "中国大百科全书·汉字", "https://www.zgbk.com/", null, null));
        store.insertEdge(edge(2, "india", "tibet", "佛教", 600, 800, "7–8 世纪",
                "likely", "中国大百科全书·藏传佛教", "https://www.zgbk.com/", null,
                "传入路径与时间有不同说法"));
    }

    @Test
    void worldViewRollsSpecificEdgesToSpheres() {
        CultureGraphView view = graph.view(null, null, null);
        assertTrue(view.nodes().stream().anyMatch(n -> n.id().equals("zhonghua") && !n.external()));
        assertTrue(view.edges().stream().anyMatch(e ->
                e.fromId().equals("zhonghua") && e.toId().equals("japan")
                        && e.members().stream().anyMatch(m -> "汉字".equals(m.medium()))));
        assertTrue(view.edges().stream().anyMatch(e ->
                e.fromId().equals("india") && e.toId().equals("zhonghua")
                        && e.members().stream().anyMatch(m -> "佛教".equals(m.medium()))));
        assertFalse(view.edges().stream().anyMatch(e ->
                e.fromId().equals("huaxia") || e.toId().equals("tibet")));
    }

    @Test
    void chinaViewKeepsJapanExternalAndTibetInternal() {
        CultureGraphView view = graph.view("zhonghua", null, null);
        assertTrue(view.nodes().stream().anyMatch(n -> n.id().equals("huaxia") && !n.external()));
        assertTrue(view.nodes().stream().anyMatch(n -> n.id().equals("tibet") && !n.external()));
        assertTrue(view.nodes().stream().anyMatch(n -> n.id().equals("japan") && n.external()));
        assertTrue(view.edges().stream().anyMatch(e ->
                e.fromId().equals("huaxia") && e.toId().equals("japan")));
        assertTrue(view.edges().stream().anyMatch(e ->
                e.fromId().equals("india") && e.toId().equals("tibet")));
    }

    @Test
    void insertEdgeWithoutSourceIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                graph.insertEdge(edge(99, "huaxia", "japan", "茶", 800, 1200, "约 9 世纪",
                        "certain", "", null, null, null)));
        assertThrows(IllegalArgumentException.class, () ->
                graph.insertEdge(edge(99, "huaxia", "japan", "茶", 800, 1200, "约 9 世纪",
                        "certain", "某书", null, null, null)));
    }

    @Test
    void parentCycleIsRejected() {
        graph.upsertNode(region("a", "zhonghua", "甲", 1, 1));
        assertThrows(IllegalArgumentException.class, () ->
                graph.upsertNode(new CultureNode("zhonghua", "a", "sphere",
                        "中华文明", "中国", null, null, null, 105.0, 35.0)));
    }

    @Test
    void unknownParentThrows() {
        assertThrows(CultureGraphNotFoundException.class, () -> graph.view("missing", null, null));
    }

    @Test
    void findEdgesMentionedInMatchesDisplayNames() {
        List<CultureEdge> edges = graph.findEdgesMentionedIn("中国怎么影响日本");
        assertEquals(1, edges.size());
        assertEquals("汉字", edges.get(0).medium());
    }

    @Test
    void findEdgesMentionedInSingleNodeIncludesIncomingEdges() {
        List<CultureEdge> edges = graph.findEdgesMentionedIn("佛教怎么传到藏区");
        assertEquals(1, edges.size());
        assertEquals("tibet", edges.get(0).toId());
        assertEquals("佛教", edges.get(0).medium());
    }

    @Test
    void unavailableGraphThrowsOnReadAndWrite() {
        CultureGraphService down = new CultureGraphService(new InMemoryCultureGraphStore(), false);
        assertThrows(CultureGraphUnavailableException.class, () -> down.view(null, null, null));
        assertThrows(CultureGraphUnavailableException.class, () -> down.findEdgesMentionedIn("中国怎么影响日本"));
        assertThrows(CultureGraphUnavailableException.class, () ->
                down.upsertNode(sphere("korea", "朝鲜半岛文化", "朝鲜半岛", 127, 37)));
        assertThrows(CultureGraphUnavailableException.class, () ->
                down.insertEdge(edge(99, "huaxia", "japan", "茶", 800, 1200, "约 9 世纪",
                        "certain", "中国大百科全书·茶", "https://www.zgbk.com/", null, null)));
    }

    private static CultureNode sphere(String id, String name, String display, double lng, double lat) {
        return new CultureNode(id, null, "sphere", name, display, null, null, null, lng, lat);
    }

    private static CultureNode region(String id, String parent, String display, double lng, double lat) {
        return new CultureNode(id, parent, "region", display, display, null, null, null, lng, lat);
    }

    private static CultureEdge edge(long id, String from, String to, String medium,
                                    Integer t0, Integer t1, String label, String conf,
                                    String title, String url, String cite, String note) {
        return new CultureEdge(id, from, to, medium, t0, t1, label, conf, title, url, cite, note);
    }
}
