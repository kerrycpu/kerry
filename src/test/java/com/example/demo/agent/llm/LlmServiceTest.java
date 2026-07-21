package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * LlmService LLM 对话与工具调用流程测试。
 */
class LlmServiceTest {

    private LlmClient llmClient;
    private PromptBuilder promptBuilder;
    private ToolCallParser toolCallParser;
    private ContextMemory contextMemory;
    private ToolRegistry toolRegistry;
    private LlmService service;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        promptBuilder = mock(PromptBuilder.class);
        toolCallParser = mock(ToolCallParser.class);
        contextMemory = mock(ContextMemory.class);
        toolRegistry = mock(ToolRegistry.class);
        service = new LlmService(
                llmClient, promptBuilder, toolCallParser, contextMemory, toolRegistry);
    }

    /**
     * 直接回复应返回并写入上下文。
     */
    @Test
    void returnsAndStoresDirectReply() {
        when(promptBuilder.buildPrompt(eq("user"), eq("hello"), anyList()))
                .thenReturn("prompt");
        when(llmClient.call("prompt")).thenReturn("reply");
        when(toolCallParser.parse("reply")).thenReturn(null);

        LlmService.ChatResult result = service.chat("user", "hello", null);

        assertTrue(result.success());
        assertEquals("reply", result.content());
        verify(contextMemory).append("user", "hello", "reply");
    }

    /**
     * 客户端异常时应返回失败结果。
     */
    @Test
    void returnsFailureWhenClientThrows() {
        when(promptBuilder.buildPrompt(anyString(), anyString(), anyList()))
                .thenReturn("prompt");
        when(llmClient.call("prompt")).thenThrow(new IllegalStateException("network error"));

        LlmService.ChatResult result = service.chat("user", "hello", null);

        assertFalse(result.success());
        assertEquals("", result.content());
        verifyNoInteractions(contextMemory);
    }

    /**
     * 直接回复工具结果时不应再次调用 LLM。
     */
    @Test
    void returnsDirectToolResultWithoutSecondLlmCall() {
        ToolCallParser.ToolCall toolCall =
                new ToolCallParser.ToolCall("weather", "南京");
        when(promptBuilder.buildPrompt(eq("user"), eq("weather"), anyList()))
                .thenReturn("prompt");
        when(llmClient.call("prompt")).thenReturn("tool-json");
        when(toolCallParser.parse("tool-json")).thenReturn(toolCall);
        when(toolRegistry.has("weather")).thenReturn(true);
        when(toolRegistry.supports("weather", "user", "weather")).thenReturn(true);
        when(toolRegistry.execute("weather", "user", "南京")).thenReturn("南京：晴，30°C");
        when(toolRegistry.isDirectReply("weather")).thenReturn(true);

        LlmService.ChatResult result = service.chat("user", "weather", null);

        assertTrue(result.success());
        assertEquals("南京：晴，30°C", result.content());
        verify(llmClient, times(1)).call(anyString());
        verify(contextMemory).append("user", "weather", "南京：晴，30°C");
    }

    /**
     * 工具调用与当前消息不匹配时应拒绝执行。
     */
    @Test
    void rejectsToolCallThatDoesNotMatchCurrentMessage() {
        ToolCallParser.ToolCall toolCall =
                new ToolCallParser.ToolCall("weather", "杭州");
        when(promptBuilder.buildPrompt(eq("user"), contains("有多远"), anyList()))
                .thenReturn("prompt");
        when(llmClient.call("prompt")).thenReturn("tool-json", "两地相距约 8 公里");
        when(toolCallParser.parse("tool-json")).thenReturn(toolCall);
        when(toolRegistry.has("weather")).thenReturn(true);
        when(toolRegistry.supports("weather", "user", "高桥云岗离西湖有多远"))
                .thenReturn(false);

        LlmService.ChatResult result =
                service.chat("user", "高桥云岗离西湖有多远", null);

        assertTrue(result.success());
        assertEquals("两地相距约 8 公里", result.content());
        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
        verify(llmClient, times(2)).call("prompt");
    }

    /**
     * 工具循环超过五轮后应停止并生成最终回复。
     */
    @Test
    void stopsToolLoopAfterFiveRoundsAndBuildsFinalReply() {
        ToolCallParser.ToolCall toolCall =
                new ToolCallParser.ToolCall("weather", "北京");
        when(promptBuilder.buildPrompt(eq("user"), eq("weather"), anyList()))
                .thenReturn("prompt");
        when(llmClient.call(anyString())).thenReturn(
                "tool-json", "tool-json", "tool-json",
                "tool-json", "tool-json", "final reply");
        when(toolCallParser.parse("tool-json")).thenReturn(toolCall);
        when(toolRegistry.has("weather")).thenReturn(true);
        when(toolRegistry.supports("weather", "user", "weather")).thenReturn(true);
        when(toolRegistry.execute("weather", "user", "北京")).thenReturn("sunny");

        LlmService.ChatResult result = service.chat("user", "weather", null);

        assertTrue(result.success());
        assertEquals("final reply", result.content());
        verify(toolRegistry, times(5)).execute("weather", "user", "北京");
        verify(llmClient, times(6)).call(anyString());
        verify(contextMemory).append("user", "weather", "final reply");
    }
}
