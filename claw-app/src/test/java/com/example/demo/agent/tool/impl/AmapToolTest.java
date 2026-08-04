package com.example.demo.agent.tool.impl;

import com.example.demo.service.amap.AmapOutcome;
import com.example.demo.service.amap.AmapService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * AmapTool 工具测试。
 */
class AmapToolTest {

    private final AmapService amapService = mock(AmapService.class);
    private final AmapTool tool = new AmapTool(amapService);

    @Test
    void execute_search_delegatesToService() {
        when(amapService.searchPoi("武汉大学", "武汉", 5))
                .thenReturn(AmapOutcome.success("名称：武汉大学"));

        String result = tool.execute("""
                {"action":"search","keywords":"武汉大学","city":"武汉"}""");

        assertTrue(result.contains("武汉大学"));
    }

    @Test
    void execute_rejectsUnknownAction() {
        assertTrue(tool.execute("{\"action\":\"fly\"}").startsWith("错误："));
    }

    @Test
    void execute_route_requiresEndpoints() {
        assertTrue(tool.execute("{\"action\":\"route\",\"origin\":\"A\"}").startsWith("错误："));
    }

    @Test
    void supports_hidesForDidiRideIntent() {
        assertFalse(tool.supports("user1", "帮我上滴滴打车看看从高桥云港到西湖要多少钱"));
        assertFalse(tool.supports("user1", "特惠快车"));
        assertFalse(tool.supports("user1", "叫个网约车去机场"));
    }

    @Test
    void supports_allowsGeneralMapQuery() {
        assertTrue(tool.supports("user1", "搜一下武汉大学在哪"));
        assertTrue(tool.supports("user1", "从高桥云港到西湖驾车怎么走"));
    }
}
