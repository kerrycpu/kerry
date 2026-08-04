package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.example.demo.agent.tool.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LlmServiceTest {

    private LlmClient llmClient;
    private PromptBuilder promptBuilder;
    private MemoryService memoryService;
    private ToolRegistry toolRegistry;
    private AgentTraceRecorder traceRecorder;
    private LlmService service;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        promptBuilder = mock(PromptBuilder.class);
        memoryService = mock(MemoryService.class);
        toolRegistry = mock(ToolRegistry.class);
        traceRecorder = mock(AgentTraceRecorder.class);
        service = new LlmService(llmClient, promptBuilder, memoryService, toolRegistry, traceRecorder);
    }

    @Test
    void returnsAndStoresDirectReply() {
        when(promptBuilder.buildPrompt(eq("user"), eq("hello"), eq("hello"), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools("user", "hello")).thenReturn(List.of());
        when(llmClient.call(eq("prompt"), isNull(), anyList())).thenReturn(LlmResponse.text("reply"));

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
        when(llmClient.call(anyString(), isNull(), anyList()))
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

        when(llmClient.call(eq("prompt"), isNull(), anyList())).thenReturn(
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
        // 首轮全重复不走无 tools 的 finalPrompt 收尾
        verify(llmClient, never()).call(argThat(p -> p != null && p.contains("请根据以上信息用自然语言回复用户")));
    }
}
