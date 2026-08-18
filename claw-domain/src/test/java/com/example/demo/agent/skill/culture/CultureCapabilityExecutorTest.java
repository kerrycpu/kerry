package com.example.demo.agent.skill.culture;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.CapabilityPrefsStore;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.service.culture.CultureEdge;
import com.example.demo.service.culture.CultureGraphService;
import com.example.demo.service.culture.HeritageCatalogService;
import com.example.demo.service.culture.HeritageEntry;
import com.example.demo.service.reply.ReplySender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CultureCapabilityExecutorTest {

    private CultureTaskStore store;
    private LlmClient llmClient;
    private CultureCapabilityExecutor executor;
    private ReplySender sender;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-03T07:00:00Z"), ZoneId.of("UTC"));
        store = new CultureTaskStore(clock, Duration.ofHours(2));
        HeritageCatalogService catalog = new HeritageCatalogService(new ObjectMapper());
        catalog.replaceAllForTests(List.of(
                new HeritageEntry(
                        "su-xiu", "\u82cf\u7ee3", List.of("\u82cf\u5dde\u523a\u7ee3"), "\u4f20\u7edf\u6280\u827a", "\u6c5f\u82cf\u82cf\u5dde",
                        "", "\u5386\u53f2\u60a0\u4e45", "\u7cbe\u7ec6\u96c5\u6d01", "\u52a0\u5de5\u523a\u7ee3", "\u6c5f\u5357\u5ba1\u7f8e", "\u6e58\u7ee3", "\u6587\u521b")));
        llmClient = mock(LlmClient.class);
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "\u540d\u79f0\uff1a\u82cf\u7ee3\n\u95e8\u7c7b\uff1a\u4f20\u7edf\u6280\u827a\n\u5730\u57df\uff1a\u6c5f\u82cf\u82cf\u5dde\n\u8fd9\u662f\u6c5f\u5357\u523a\u7ee3\u7684\u4ee3\u8868\u3002"));
        ToolRegistry tools = mock(ToolRegistry.class);
        CapabilityPrefsStore prefsStore = mock(CapabilityPrefsStore.class);
        CultureCapabilityPlanner planner = new CultureCapabilityPlanner(llmClient, new ObjectMapper());
        executor = new CultureCapabilityExecutor(
                store, planner, catalog,
                new SourceVerificationSkill(tools, prefsStore, new ObjectMapper()),
                tools, llmClient, new ObjectMapper(), clock);
        sender = mock(ReplySender.class);
    }

    @Test
    void handle_suzhouEmbroidery_repliesWithCraft() throws Exception {
        boolean ok = executor.handle("u1", "\u4ecb\u7ecd\u4e00\u4e0b\u82cf\u7ee3", "", sender);

        assertTrue(ok);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), text.capture());
        assertTrue(text.getValue().contains("\u82cf\u7ee3"));
        assertTrue(store.get("u1").orElseThrow().topic().contains("\u82cf\u7ee3"));
    }

    @Test
    void handle_visionFace_identifiesAndExplains() throws Exception {
        when(llmClient.call(anyString())).thenAnswer(inv -> {
            String prompt = inv.getArgument(0);
            if (prompt.contains("\u56fe\u7247\u63cf\u8ff0") || prompt.contains("\u89c6\u89c9")) {
                return LlmResponse.text("{\"topic\":\"\u4eac\u5267\u8138\u8c31\",\"category\":\"\u4f20\u7edf\u620f\u5267\",\"note\":\"\u7ea2\u8272\u8138\u8c31\u591a\u89c1\"}");
            }
            return LlmResponse.text("\u8fd9\u662f\u4eac\u5267\u8138\u8c31\u3002\u7ea2\u8272\u4ee3\u8868\u5fe0\u52c7\u3002");
        });

        boolean ok = executor.handle("u1", "\u8fd9\u662f\u4ec0\u4e48", "\u7ea2\u8272\u4eac\u5267\u8138\u8c31\u7279\u5199", sender);

        assertTrue(ok);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), text.capture());
        assertTrue(text.getValue().contains("\u8138\u8c31") || text.getValue().contains("\u5fe0\u52c7"));
    }

    @Test
    void handle_influenceQuestion_usesGraphEdgesInPrompt() throws Exception {
        CultureGraphService graph = mock(CultureGraphService.class);
        when(graph.isAvailable()).thenReturn(true);
        when(graph.findEdgesMentionedIn("中国怎么影响日本")).thenReturn(List.of(
                new CultureEdge(1, "huaxia", "japan", "汉字", 400, 900, "5–9 世纪",
                        "certain", "中国大百科全书·汉字", "https://www.zgbk.com/", null, null)));
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("汉字大约在 5–9 世纪由华夏传入日本。"));
        CultureCapabilityExecutor graphExecutor = executorWithGraph(graph);

        assertTrue(graphExecutor.handle("u1", "中国怎么影响日本", "", sender));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient, atLeastOnce()).call(prompt.capture());
        assertTrue(prompt.getAllValues().stream().anyMatch(p ->
                p.contains("汉字") && p.contains("不得添加图中没有的传播关系")));
        verify(sender).sendText(eq("u1"), contains("汉字"));
    }

    @Test
    void handle_influenceQuestion_emptyGraphSaysMissing() throws Exception {
        CultureGraphService graph = mock(CultureGraphService.class);
        when(graph.isAvailable()).thenReturn(true);
        when(graph.findEdgesMentionedIn(anyString())).thenReturn(List.of());
        CultureCapabilityExecutor graphExecutor = executorWithGraph(graph);

        assertTrue(graphExecutor.handle("u1", "茶道是怎么传到日本的", "", sender));
        verify(sender).sendText(eq("u1"), contains("图里还没有"));
        verify(llmClient, never()).call(argThat(p -> p != null && p.contains("你是 AI 非遗文化讲解员")));
    }

    @Test
    void handle_influenceQuestion_unavailableGraph() throws Exception {
        CultureGraphService graph = mock(CultureGraphService.class);
        when(graph.isAvailable()).thenReturn(false);
        CultureCapabilityExecutor graphExecutor = executorWithGraph(graph);

        assertTrue(graphExecutor.handle("u1", "中国怎么影响日本", "", sender));
        verify(sender).sendText(eq("u1"), contains("图谱暂不可用"));
    }

    private CultureCapabilityExecutor executorWithGraph(CultureGraphService graph) {
        Clock clock = Clock.fixed(Instant.parse("2026-08-03T07:00:00Z"), ZoneId.of("UTC"));
        HeritageCatalogService catalog = new HeritageCatalogService(new ObjectMapper());
        catalog.replaceAllForTests(List.of());
        ToolRegistry tools = mock(ToolRegistry.class);
        CapabilityPrefsStore prefsStore = mock(CapabilityPrefsStore.class);
        CultureCapabilityPlanner planner = new CultureCapabilityPlanner(llmClient, new ObjectMapper());
        return new CultureCapabilityExecutor(
                store, planner, catalog,
                new SourceVerificationSkill(tools, prefsStore, new ObjectMapper()),
                tools, llmClient, new ObjectMapper(), clock, null, graph);
    }
}
