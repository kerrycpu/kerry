package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class McDonaldsTurnClassifierTest {

    private LlmClient llmClient;
    private McDonaldsTurnClassifier classifier;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        classifier = new McDonaldsTurnClassifier(llmClient, new ObjectMapper());
    }

    @Test
    void classify_cancelOrderDuringPayment_withoutLlm() {
        McDonaldsSession session = paymentSession("1030927780000659981142158922");

        McDonaldsTurnClassifier.TurnClassification result = classifier.classify("取消订单", session);

        assertEquals(McDonaldsTurnClassifier.TurnIntent.CANCEL, result.intent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void classify_paidDuringPayment_withoutLlm() {
        McDonaldsSession session = paymentSession("1030927780000659981142158922");

        McDonaldsTurnClassifier.TurnClassification result = classifier.classify("我已支付", session);

        assertEquals(McDonaldsTurnClassifier.TurnIntent.PAID, result.intent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void classify_exitTopicDuringOrdering_usesLlm() {
        McDonaldsSession session = new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "[]", "", "", "", System.currentTimeMillis());
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("{\"intent\":\"exit\"}"));

        McDonaldsTurnClassifier.TurnClassification result =
                classifier.classify("每天晚上8点汇报今日新闻", session);

        assertEquals(McDonaldsTurnClassifier.TurnIntent.EXIT, result.intent());
        verify(llmClient).call(anyString());
    }

    @Test
    void classify_continueMealSelection_usesLlmForLongPhrase() {
        McDonaldsSession session = new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "[]", "", "", "", System.currentTimeMillis());
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("{\"intent\":\"continue\"}"));

        McDonaldsTurnClassifier.TurnClassification result =
                classifier.classify("帮我再加一杯大杯可乐", session);

        assertEquals(McDonaldsTurnClassifier.TurnIntent.CONTINUE, result.intent());
        verify(llmClient).call(anyString());
    }

    private static McDonaldsSession paymentSession(String orderId) {
        return new McDonaldsSession(
                McDonaldsSession.State.WAITING_PAYMENT,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "[]", "¥30", orderId, "https://pay.example/h5", System.currentTimeMillis());
    }
}
