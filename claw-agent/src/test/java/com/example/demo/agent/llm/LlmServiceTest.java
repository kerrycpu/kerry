package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.example.demo.agent.tool.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LlmServiceTest {

    private ChatRoundClient chatRoundClient;
    private PromptBuilder promptBuilder;
    private MemoryService memoryService;
    private ToolRegistry toolRegistry;
    private AgentTraceRecorder traceRecorder;
    private LlmService service;

    @BeforeEach
    void setUp() {
        chatRoundClient = mock(ChatRoundClient.class);
        promptBuilder = mock(PromptBuilder.class);
        memoryService = mock(MemoryService.class);
        toolRegistry = mock(ToolRegistry.class);
        traceRecorder = mock(AgentTraceRecorder.class);
        service = new LlmService(chatRoundClient, promptBuilder, memoryService, toolRegistry, traceRecorder);
    }

    @Test
    void returnsAndStoresDirectReply() {
        when(promptBuilder.buildPrompt(eq("user"), eq("hello"), eq("hello"), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools("user", "hello")).thenReturn(List.of());
        when(chatRoundClient.complete(eq("user"), eq("prompt"), anyList())).thenReturn(LlmResponse.text("reply"));

        LlmService.ChatResult result = service.chat("user", "hello");

        assertTrue(result.success());
        assertEquals("reply", result.content());
        verify(memoryService).append("user", "hello", "reply");
        verify(memoryService).recordWorkMemory(eq("user"), eq("hello"), anyList());
        verify(memoryService).recordWorkMemory(eq("user"), eq("hello"), anyList());
    }

    @Test
    void returnsFailureWhenClientThrows() {
        when(promptBuilder.buildPrompt(anyString(), anyString(), anyString(), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools(anyString(), anyString())).thenReturn(List.of());
        when(chatRoundClient.complete(anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("network error"));

        LlmService.ChatResult result = service.chat("user", "hello");

        assertFalse(result.success());
        verifyNoInteractions(memoryService);
    }

    @Test
    void firstAllDuplicateRoundContinuesThenAllowsWriteTool() {
        when(promptBuilder.buildPrompt(anyString(), anyString(), anyString(), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools(anyString(), anyString())).thenReturn(List.of());
        when(toolRegistry.has("news")).thenReturn(true);
        when(toolRegistry.has("feishu_docs")).thenReturn(true);
        when(toolRegistry.supports(eq("news"), anyString(), anyString())).thenReturn(true);
        when(toolRegistry.supports(eq("feishu_docs"), anyString(), anyString())).thenReturn(true);
        when(toolRegistry.execute(eq("news"), anyString(), anyString(), any())).thenReturn("热搜列表");
        when(toolRegistry.execute(eq("feishu_docs"), anyString(), anyString(), any())).thenReturn("写入成功");

        when(chatRoundClient.complete(eq("user"), eq("prompt"), anyList())).thenReturn(
                LlmResponse.toolCalls(List.of(
                        new LlmResponse.ToolCall("1", "news", "{\"count\":10}"))),
                LlmResponse.toolCalls(List.of(
                        new LlmResponse.ToolCall("2", "news", "{\"count\":10}"))),
                LlmResponse.toolCalls(List.of(
                        new LlmResponse.ToolCall("3", "feishu_docs",
                                "{\"action\":\"append_content\",\"doc_id\":\"d1\",\"content\":\"x\"}"))),
                LlmResponse.text("已写入文档"));

        LlmService.ChatResult result = service.chat("user", "写入热搜到文档");

        assertTrue(result.success());
        assertEquals("已写入文档", result.content());
        verify(toolRegistry, times(1)).execute(eq("news"), anyString(), anyString(), any());
        verify(toolRegistry, times(1)).execute(eq("feishu_docs"), anyString(), anyString(), any());
        verify(chatRoundClient, never()).complete(
                any(),
                argThat(p -> p != null && p.contains("请根据以上信息用自然语言回复用户")),
                isNull());
    }

    @Test
    void streamingTextFromToolRound_isNotForwardedToUser() {
        when(promptBuilder.buildPrompt(anyString(), anyString(), anyString(), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools("user", "draw a flowchart")).thenReturn(List.of());
        when(toolRegistry.has("drawio")).thenReturn(true);
        when(toolRegistry.supports("drawio", "user", "draw a flowchart")).thenReturn(true);
        when(toolRegistry.execute("drawio", "user", "{\"action\":\"create\"}", "draw a flowchart"))
                .thenReturn("SUCCESS: diagram is being generated");

        when(chatRoundClient.stream(eq("user"), anyString(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    Consumer<String> onDelta = invocation.getArgument(3);
                    onDelta.accept("我这就帮你");
                    onDelta.accept("生成流程图");
                    return LlmResponse.toolCalls(List.of(
                            new LlmResponse.ToolCall(
                                    "call-1", "drawio", "{\"action\":\"create\"}")));
                })
                .thenAnswer(invocation -> {
                    Consumer<String> onDelta = invocation.getArgument(3);
                    onDelta.accept("流程图已");
                    onDelta.accept("生成");
                    return LlmResponse.text("流程图已生成");
                });

        List<String> deltas = new java.util.ArrayList<>();
        LlmService.ChatResult result = service.chat(
                "user", "draw a flowchart", "draw a flowchart", deltas::add, null);

        assertTrue(result.success());
        assertEquals("流程图已生成", result.content());
        assertEquals(List.of("流程图已生成"), deltas);
        verify(toolRegistry).execute("drawio", "user", "{\"action\":\"create\"}", "draw a flowchart");
        verify(chatRoundClient, times(2)).stream(
                eq("user"), anyString(), any(), any(), any());
    }
}
