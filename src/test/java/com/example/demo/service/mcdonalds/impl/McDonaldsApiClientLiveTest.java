package com.example.demo.service.mcdonalds.impl;

import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 麦当劳 MCP 联调测试（需配置 MCD_MCP_TOKEN）。
 */
@SpringBootTest
@ActiveProfiles("local")
class McDonaldsApiClientLiveTest {

    @Autowired
    private McDonaldsApiClient apiClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void campaignCalendar_withDevToken() {
        McDonaldsOutcome outcome = apiClient.callToolWithDevToken(
                "campaign-calendar", objectMapper.createObjectNode());
        assertTrue(outcome.success(), () -> "MCP 失败: " + outcome.errorMessage());
        assertNotNull(outcome.text());
        assertFalse(outcome.text().isBlank());
    }
}
