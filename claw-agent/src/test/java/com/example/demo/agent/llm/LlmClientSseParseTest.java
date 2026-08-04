package com.example.demo.agent.llm;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmClientSseParseTest {

    @Test
    void parseSseStream_emitsContentDeltas() throws Exception {
        String sse = """
                data: {"choices":[{"delta":{"content":"你"}}]}

                data: {"choices":[{"delta":{"content":"好"}}]}

                data: [DONE]
                """;
        LlmClient client = new LlmClient(new ObjectMapper());
        List<String> deltas = new ArrayList<>();
        LlmClient.LlmResponse resp = client.parseSseStream(
                new BufferedReader(new StringReader(sse)), deltas::add);

        assertFalse(resp.hasToolCalls());
        assertEquals("你好", resp.content());
        assertEquals(List.of("你", "好"), deltas);
    }

    @Test
    void parseSseStream_emitsReasoningContent() throws Exception {
        String sse = """
                data: {"choices":[{"delta":{"reasoning_content":"先想"}}]}

                data: {"choices":[{"delta":{"reasoning_content":"一步"}}]}

                data: {"choices":[{"delta":{"content":"答"}}]}

                data: [DONE]
                """;
        LlmClient client = new LlmClient(new ObjectMapper());
        List<String> deltas = new ArrayList<>();
        List<String> thinking = new ArrayList<>();
        LlmClient.LlmResponse resp = client.parseSseStream(
                new BufferedReader(new StringReader(sse)), deltas::add, thinking::add);

        assertEquals("答", resp.content());
        assertEquals(List.of("答"), deltas);
        assertEquals(List.of("先想", "一步"), thinking);
    }

    @Test
    void parseSseStream_toolCalls_noTextDeltas() throws Exception {
        String sse = ""
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"weather\",\"arguments\":\"{\\\"city\\\"\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\":\\\"北京\\\"}\"}}]}}]}\n\n"
                + "data: [DONE]\n";
        LlmClient client = new LlmClient(new ObjectMapper());
        List<String> deltas = new ArrayList<>();
        LlmClient.LlmResponse resp = client.parseSseStream(
                new BufferedReader(new StringReader(sse)), deltas::add);

        assertTrue(resp.hasToolCalls());
        assertEquals(1, resp.toolCalls().size());
        assertEquals("weather", resp.toolCalls().get(0).name());
        assertTrue(resp.toolCalls().get(0).arguments().contains("北京"));
        assertTrue(deltas.isEmpty());
    }
}
