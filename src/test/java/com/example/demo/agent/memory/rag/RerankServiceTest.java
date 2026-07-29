package com.example.demo.agent.memory.rag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RerankServiceTest {

    @Test
    void passthroughLessThanTopK() {
        RerankService rerank = RerankService.passthrough();
        List<String> chunks = List.of("a", "b");

        List<String> result = rerank.rerank("query", chunks, 5);

        assertEquals(2, result.size());
        assertEquals("a", result.get(0));
        assertEquals("b", result.get(1));
    }

    @Test
    void passthroughMoreThanTopK() {
        RerankService rerank = RerankService.passthrough();
        List<String> chunks = List.of("a", "b", "c", "d", "e");

        List<String> result = rerank.rerank("query", chunks, 3);

        assertEquals(3, result.size());
        assertEquals("a", result.get(0));
        assertEquals("c", result.get(2));
    }

    @Test
    void passthroughEmpty() {
        RerankService rerank = RerankService.passthrough();

        List<String> result = rerank.rerank("query", List.of(), 5);

        assertTrue(result.isEmpty());
    }
}
