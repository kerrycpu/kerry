package com.example.demo.agent.skill.didi;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DidiIntentClassifierTest {

    private LlmClient llmClient;
    private DidiIntentClassifier classifier;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        classifier = new DidiIntentClassifier(llmClient, new ObjectMapper());
    }

    @Test
    void classify_listOrders() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "{\"intent\":\"list_orders\",\"origin\":\"\",\"destination\":\"\",\"city\":\"\",\"order_id\":\"\"}"));

        DidiIntentClassifier.Classification result = classifier.classify("现在滴滴有没有叫车订单");

        assertEquals(DidiIntent.Type.LIST_ORDERS, result.intent());
    }

    @Test
    void classify_none() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "{\"intent\":\"none\",\"origin\":\"\",\"destination\":\"\",\"city\":\"\",\"order_id\":\"\"}"));

        DidiIntentClassifier.Classification result = classifier.classify("今天天气怎么样");

        assertFalse(result.isDidiRelated());
    }

    @Test
    void classify_cancel() {
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "{\"intent\":\"cancel\",\"origin\":\"\",\"destination\":\"\",\"city\":\"\",\"order_id\":\"\"}"));

        DidiIntentClassifier.Classification result = classifier.classify("取消订单");

        assertEquals(DidiIntent.Type.CANCEL, result.intent());
    }
}
