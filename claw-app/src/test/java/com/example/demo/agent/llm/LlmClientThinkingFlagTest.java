package com.example.demo.agent.llm;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LlmClientThinkingFlagTest {

    @Test
    void deepseek_enablesThinkingAndEffort() {
        Map<String, Object> body = new LinkedHashMap<>();
        LlmClient.applyThinkingFlag(body, "deepseek-v4-flash", true);
        @SuppressWarnings("unchecked")
        Map<String, Object> thinking = (Map<String, Object>) body.get("thinking");
        assertEquals("enabled", thinking.get("type"));
        assertEquals("high", body.get("reasoning_effort"));
    }

    @Test
    void deepseek_disablesThinkingExplicitly() {
        Map<String, Object> body = new LinkedHashMap<>();
        LlmClient.applyThinkingFlag(body, "deepseek-v4-pro", false);
        @SuppressWarnings("unchecked")
        Map<String, Object> thinking = (Map<String, Object>) body.get("thinking");
        assertEquals("disabled", thinking.get("type"));
        assertFalse(body.containsKey("reasoning_effort"));
    }

    @Test
    void qwen_setsEnableThinking() {
        Map<String, Object> body = new LinkedHashMap<>();
        LlmClient.applyThinkingFlag(body, "qwen3.7-plus", true);
        assertEquals(true, body.get("enable_thinking"));
    }
}
