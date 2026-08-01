package com.example.demo.service.mcdonalds.impl;

import com.example.demo.agent.memory.McDonaldsUserBinding;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Field;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 麦当劳 MCP 响应解析单元测试。
 */
class McDonaldsApiClientTest {

    private RestTemplate restTemplate;
    private McDonaldsApiClient apiClient;
    private McDonaldsUserBindingStore bindingStore;

    @BeforeEach
    void setUp() throws Exception {
        restTemplate = mock(RestTemplate.class);
        bindingStore = mock(McDonaldsUserBindingStore.class);
        when(bindingStore.require("u1")).thenReturn(
                new McDonaldsUserBinding("13800000000", "test-token", java.time.Instant.now()));

        apiClient = new McDonaldsApiClient(
                new ObjectMapper(),
                bindingStore,
                "https://mcp.mcd.cn",
                "",
                true,
                Duration.ofSeconds(5),
                Duration.ofSeconds(30));

        Field field = McDonaldsApiClient.class.getDeclaredField("restTemplate");
        field.setAccessible(true);
        field.set(apiClient, restTemplate);
    }

    @Test
    void callTool_prefersContentTextWhenStructuredContentEmpty() {
        String markdown = """
                ### 当前时间：2026-07-31 09:00:00
                ### 活动列表：
                #### 7月31日 今日
                - **活动标题**：测试活动
                """;
        String body = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "result": {
                    "structuredContent": {},
                    "content": [{"type": "text", "text": %s}]
                  }
                }
                """.formatted(new ObjectMapper().writeValueAsString(markdown));

        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(new ResponseEntity<>(body, HttpStatus.OK));

        McDonaldsOutcome outcome = apiClient.callTool("u1", "campaign-calendar", new ObjectMapper().createObjectNode());

        assertTrue(outcome.success(), outcome.errorMessage());
        assertTrue(outcome.text().contains("活动列表"));
        assertTrue(outcome.text().contains("测试活动"));
    }

    @Test
    void callTool_prefersMarkdownOverGenericRequestSuccessAck() {
        String markdown = """
                ### 当前时间：2026-07-31 09:00:00
                ### 活动列表：
                #### 7月31日 今日
                - **活动标题**：芝芝火腿扒堡回归
                """;
        String body = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "result": {
                    "structuredContent": {
                      "success": true,
                      "code": 200,
                      "message": "请求成功"
                    },
                    "content": [{"type": "text", "text": %s}]
                  }
                }
                """.formatted(new ObjectMapper().writeValueAsString(markdown));

        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(new ResponseEntity<>(body, HttpStatus.OK));

        McDonaldsOutcome outcome = apiClient.callTool("u1", "campaign-calendar", new ObjectMapper().createObjectNode());

        assertTrue(outcome.success(), outcome.errorMessage());
        assertTrue(outcome.text().contains("活动列表"));
        assertFalse(outcome.text().contains("请求成功"));
        assertTrue(outcome.text().length() > 20);
    }

    @Test
    void callTool_returnsErrorWhenMcpMarksIsError() {
        String body = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "result": {
                    "isError": true,
                    "content": [{"type": "text", "text": "Token 无效"}]
                  }
                }
                """;

        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(new ResponseEntity<>(body, HttpStatus.OK));

        McDonaldsOutcome outcome = apiClient.callTool("u1", "campaign-calendar", new ObjectMapper().createObjectNode());

        assertFalse(outcome.success());
        assertTrue(outcome.errorMessage().contains("Token 无效"));
    }
}
