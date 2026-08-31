package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link LangChain4jChatRoundClient} 把 ChatResponse 映射为 {@link LlmResponse}。
 */
class LangChain4jChatRoundClientTest {

    @Test
    void mapsAiMessageTextToLlmResponse() {
        ChatModel model = mock(ChatModel.class);
        when(model.chat(any(ChatRequest.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from("你好")).build());
        LangChain4jChatRoundClient client = new LangChain4jChatRoundClient(
                model, null, mock(LangChain4jToolBridge.class), mock(LlmClient.class));
        LlmResponse r = client.complete("u", "prompt", List.of());
        assertEquals("你好", r.content());
        assertFalse(r.hasToolCalls());
    }

    @Test
    void mapsToolExecutionRequests() {
        ChatModel model = mock(ChatModel.class);
        ToolExecutionRequest treq = ToolExecutionRequest.builder()
                .id("1").name("weather").arguments("{\"city\":\"武汉\"}").build();
        when(model.chat(any(ChatRequest.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from(treq)).build());
        LangChain4jChatRoundClient client = new LangChain4jChatRoundClient(
                model, null, mock(LangChain4jToolBridge.class), mock(LlmClient.class));
        LlmResponse r = client.complete("u", "prompt", List.of());
        assertTrue(r.hasToolCalls());
        assertEquals("weather", r.toolCalls().get(0).name());
        assertEquals("{\"city\":\"武汉\"}", r.toolCalls().get(0).arguments());
    }
}
