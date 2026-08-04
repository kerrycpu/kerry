package com.example.demo.service.mcdonalds.impl;

import com.example.demo.service.mcdonalds.McDonaldsMcpTokenSource;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 麦当劳 MCP 联调测试（需环境变量 {@code MCD_MCP_TOKEN}）。
 *
 * <p>不依赖完整 {@code @SpringBootTest}，以便在 {@code claw-infra} 模块内独立运行。</p>
 */
@EnabledIfEnvironmentVariable(named = "MCD_MCP_TOKEN", matches = ".+")
class McDonaldsApiClientLiveTest {

    private McDonaldsApiClient apiClient;
    private ObjectMapper objectMapper;

    /**
     * 使用环境变量 Token 构造客户端。
     */
    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        String token = System.getenv("MCD_MCP_TOKEN");
        McDonaldsMcpTokenSource tokenSource = userId -> Optional.ofNullable(token).filter(t -> !t.isBlank());
        apiClient = new McDonaldsApiClient(
                objectMapper,
                tokenSource,
                System.getenv().getOrDefault("MCD_MCP_URL", "https://mcp.mcd.cn"),
                token,
                true,
                Duration.ofSeconds(5),
                Duration.ofSeconds(30));
    }

    /**
     * 使用开发 Token 拉取活动日历，验证 MCP 连通。
     */
    @Test
    void campaignCalendar_withDevToken() {
        McDonaldsOutcome outcome = apiClient.callToolWithDevToken(
                "campaign-calendar", objectMapper.createObjectNode());
        assertTrue(outcome.success(), () -> "MCP 失败: " + outcome.errorMessage());
        assertNotNull(outcome.text());
        assertFalse(outcome.text().isBlank());
    }
}
