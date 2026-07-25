package com.example.demo.service.train.impl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Train12306McpService 参数校验与 MCP 错误映射测试。
 */
class Train12306McpServiceTest {

    private final Mcp12306ProcessClient mcpClient = mock(Mcp12306ProcessClient.class);
    private final Train12306McpService service = new Train12306McpService(mcpClient, true);

    @Test
    void rejectsMissingStations() {
        var outcome = service.query(" ", "上海", "2026-07-24", "", 5);
        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("出发站"));
        verifyNoInteractions(mcpClient);
    }

    @Test
    void rejectsInvalidDateFormat() {
        var outcome = service.query("北京", "上海", "07-24", "", 5);
        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("yyyy-MM-dd"));
    }

    @Test
    void mapsStationNotFoundError() throws Exception {
        when(mcpClient.callTool(eq("get-tickets"), anyMap()))
                .thenReturn("Error: Station not found. FromStationResult: null, ToStationResult: null.");

        var outcome = service.query("未知城", "上海", "2026-07-24", "", 3);

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("未找到对应车站"));
    }

    @Test
    void returnsFormattedTickets() throws Exception {
        when(mcpClient.callTool(eq("get-tickets"), anyMap()))
                .thenReturn("G1 北京南 -> 上海虹桥 06:30 -> 11:24");

        var outcome = service.query("北京南", "上海虹桥", "2026-07-24", "G", 2);

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("G1"));
    }
}
