package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class McDonaldsChoiceResolverTest {

    private LlmClient llmClient;
    private McDonaldsChoiceResolver resolver;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        resolver = new McDonaldsChoiceResolver(llmClient, new ObjectMapper());
    }

    @Test
    void resolveChoiceIndex_usesRuleForNumericReply() {
        int idx = resolver.resolveChoiceIndex("2", List.of("A店", "B店"), "选门店");
        assertEquals(2, idx);
        verifyNoInteractions(llmClient);
    }

    @Test
    void resolveChoiceIndex_usesLlmForNaturalLanguage() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("{\"index\":1}"));
        int idx = resolver.resolveChoiceIndex("就西湖那家", List.of("西湖店", "滨江店"), "选门店");
        assertEquals(1, idx);
        verify(llmClient).call(anyString());
    }

    @Test
    void extractNewAddress_parsesPipedFormatWithoutLlm() {
        Optional<McDonaldsChoiceResolver.NewAddress> address = resolver.extractNewAddress(
                "杭州|张三|13812345678|清竹园9号楼|2单元508");
        assertTrue(address.isPresent());
        assertEquals("杭州", address.get().city());
        assertEquals("13812345678", address.get().phone());
        verifyNoInteractions(llmClient);
    }

    @Test
    void extractNewAddress_usesLlmForNaturalLanguage() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"city":"杭州","contactName":"张三","phone":"13812345678",
                "address":"清竹园9号楼","addressDetail":"2单元508"}
                """));
        Optional<McDonaldsChoiceResolver.NewAddress> address = resolver.extractNewAddress(
                "送到杭州清竹园9号楼2单元508，张三13812345678");
        assertTrue(address.isPresent());
        assertEquals("张三", address.get().contactName());
        verify(llmClient).call(anyString());
    }
}
