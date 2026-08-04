package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * WeatherCityResolver LLM 映射测试。
 */
class WeatherCityResolverTest {

    private final LlmClient llmClient = mock(LlmClient.class);
    private final WeatherCityResolver resolver = new WeatherCityResolver(llmClient, new ObjectMapper());

    @Test
    void resolve_mapsScenicSpotViaLlm() {
        when(llmClient.call(contains("千岛湖")))
                .thenReturn(LlmResponse.text("{\"city\":\"淳安\"}"));

        assertEquals("淳安", resolver.resolve("千岛湖", ""));
        verify(llmClient).call(contains("千岛湖"));
    }

    @Test
    void resolve_usesHintOnLlmFailure() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("invalid"));

        assertEquals("淳安", resolver.resolve("千岛湖", "淳安"));
    }

    @Test
    void resolve_returnsHintWhenDestinationEmpty() {
        assertEquals("杭州", resolver.resolve("", "杭州"));
        verifyNoInteractions(llmClient);
    }
}
