package com.example.demo.agent.tool.impl;

import com.example.demo.service.train.TrainQueryOutcome;
import com.example.demo.service.train.TrainQueryService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TrainTicketTool 工具测试。
 */
class TrainTicketToolTest {

    private final TrainQueryService trainQueryService = mock(TrainQueryService.class);
    private final TrainTicketTool tool = new TrainTicketTool(trainQueryService);

    @Test
    void execute_returnsServiceError() {
        when(trainQueryService.query(anyString(), anyString(), anyString(), anyString(), anyInt()))
                .thenReturn(TrainQueryOutcome.failure("错误：未找到对应车站"));

        String result = tool.execute("""
                {"from":"北京","to":"上海","date":"2026-07-24"}""");

        assertTrue(result.startsWith("错误："));
    }

    @Test
    void execute_formatsSuccessResult() {
        when(trainQueryService.query("北京南", "上海虹桥", "2026-07-24", "G", 8))
                .thenReturn(TrainQueryOutcome.success("G1 有票"));

        String result = tool.execute("""
                {"from":"北京南","to":"上海虹桥","date":"2026-07-24","train_type":"G"}""");

        assertTrue(result.contains("北京南 → 上海虹桥"));
        assertTrue(result.contains("G1 有票"));
    }

    @Test
    void execute_defaultsToGdFilterAndLimit8() {
        when(trainQueryService.query("南京", "上海", "2026-08-04", "GD", 8))
                .thenReturn(TrainQueryOutcome.success("G7001 二等:有"));

        String result = tool.execute("""
                {"from":"南京","to":"上海","date":"2026-08-04"}""");

        assertTrue(result.contains("G7001"));
        verify(trainQueryService).query("南京", "上海", "2026-08-04", "GD", 8);
    }
}
