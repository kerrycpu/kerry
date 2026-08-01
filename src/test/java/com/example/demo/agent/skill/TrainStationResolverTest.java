package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.service.train.StationRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TrainStationResolver LLM 映射测试。
 */
class TrainStationResolverTest {

    private final LlmClient llmClient = mock(LlmClient.class);
    private final StationRegistry stationRegistry = mock(StationRegistry.class);
    private final TrainStationResolver resolver = new TrainStationResolver(
            llmClient, new ObjectMapper(), stationRegistry);

    @Test
    void resolveToStation_skipsLlmWhenAlreadyKnown() {
        when(stationRegistry.resolveCode("凯里南")).thenReturn(Optional.of("QKW"));

        assertEquals("凯里南", resolver.resolveToStation("凯里南", ""));
        verifyNoInteractions(llmClient);
    }

    @Test
    void resolveToStation_mapsRegionViaLlm() {
        when(stationRegistry.resolveCode("黔东南")).thenReturn(Optional.empty());
        when(stationRegistry.resolveCode("凯里南")).thenReturn(Optional.of("QKW"));
        when(llmClient.call(contains("黔东南")))
                .thenReturn(LlmResponse.text("{\"station\":\"凯里南\"}"));

        assertEquals("凯里南", resolver.resolveToStation("黔东南", ""));
        verify(llmClient).call(contains("黔东南"));
    }

    @Test
    void resolveToStation_usesHintOnLlmFailure() {
        when(stationRegistry.resolveCode(anyString())).thenReturn(Optional.empty());
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("invalid"));

        assertEquals("凯里南", resolver.resolveToStation("黔东南", "凯里南"));
    }
}
