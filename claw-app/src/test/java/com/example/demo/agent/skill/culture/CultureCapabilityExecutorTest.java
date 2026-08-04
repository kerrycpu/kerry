package com.example.demo.agent.skill.culture;

import com.example.demo.service.culture.HeritageEntry;

import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.service.culture.HeritageCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * CultureCapabilityExecutor 文本讲解测试。
 */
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
                        "苏绣", List.of("苏州刺绣"), "传统技艺", "江苏苏州",
                        "历史悠久", "精细雅洁", "劈丝刺绣", "江南审美", "湘绣", "文创")));
        llmClient = mock(LlmClient.class);
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "名称：苏绣\n门类：传统技艺\n地域：江苏苏州\n这是江南刺绣的代表。"));
        ToolRegistry tools = mock(ToolRegistry.class);
        CultureCapabilityPlanner planner =
                new CultureCapabilityPlanner(llmClient, new ObjectMapper());
        executor = new CultureCapabilityExecutor(
                store, planner, catalog, tools, llmClient, new ObjectMapper(), clock);
        sender = mock(ReplySender.class);
    }

    @Test
    void handle_suzhouEmbroidery_repliesWithCraft() throws Exception {
        boolean ok = executor.handle("u1", "介绍一下苏绣", "", sender);

        assertTrue(ok);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), text.capture());
        assertTrue(text.getValue().contains("苏绣"));
        assertTrue(store.get("u1").orElseThrow().topic().contains("苏绣"));
    }

    @Test
    void handle_visionFace_identifiesAndExplains() throws Exception {
        when(llmClient.call(anyString())).thenAnswer(inv -> {
            String p = inv.getArgument(0);
            if (p.contains("图片描述") || p.contains("视觉")) {
                return LlmResponse.text("{\"topic\":\"京剧脸谱\",\"category\":\"传统戏剧\",\"note\":\"红色脸谱多见\"}");
            }
            return LlmResponse.text("这是京剧脸谱。红色代表忠勇。");
        });

        boolean ok = executor.handle("u1", "这是什么", "红色京剧脸谱特写", sender);

        assertTrue(ok);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), text.capture());
        assertTrue(text.getValue().contains("脸谱") || text.getValue().contains("忠勇"));
    }
}
