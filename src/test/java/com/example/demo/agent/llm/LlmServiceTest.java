package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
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
    private ContextMemory contextMemory;
    private ToolRegistry toolRegistry;
    private AgentTraceRecorder traceRecorder;
    private LlmService service;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        promptBuilder = mock(PromptBuilder.class);
        contextMemory = mock(ContextMemory.class);
        toolRegistry = mock(ToolRegistry.class);
        traceRecorder = mock(AgentTraceRecorder.class);
        service = new LlmService(llmClient, promptBuilder, contextMemory, toolRegistry, traceRecorder);
    }

    @Test
    void returnsAndStoresDirectReply() {
        when(promptBuilder.buildPrompt(eq("user"), eq("hello"), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools("user", "hello")).thenReturn(List.of());
        when(llmClient.call(eq("prompt"), isNull(), anyList())).thenReturn(LlmResponse.text("reply"));

        LlmService.ChatResult result = service.chat("user", "hello");

        assertTrue(result.success());
        assertEquals("reply", result.content());
        verify(contextMemory).append("user", "hello", "reply");
    }

    @Test
    void returnsFailureWhenClientThrows() {
        when(promptBuilder.buildPrompt(anyString(), anyString(), anyList())).thenReturn("prompt");
        when(toolRegistry.buildOpenAiTools(anyString(), anyString())).thenReturn(List.of());
        when(llmClient.call(anyString(), isNull(), anyList()))
                .thenThrow(new IllegalStateException("network error"));

        LlmService.ChatResult result = service.chat("user", "hello");

        assertFalse(result.success());
        verifyNoInteractions(contextMemory);
    }
}
