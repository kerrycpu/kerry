package com.example.demo.agent.tool.impl;

import com.example.demo.service.horoscope.HoroscopeOutcome;
import com.example.demo.service.horoscope.HoroscopeService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * HoroscopeTool 工具测试。
 */
class HoroscopeToolTest {

    private final HoroscopeService horoscopeService = mock(HoroscopeService.class);
    private final HoroscopeTool tool = new HoroscopeTool(horoscopeService);

    @Test
    void execute_delegatesToService() {
        when(horoscopeService.query("双鱼座", "", "today"))
                .thenReturn(HoroscopeOutcome.success("今日运势不错"));

        String result = tool.execute("""
                {"sign":"双鱼座","fortune_type":"today"}""");

        assertEquals("今日运势不错", result);
        verify(horoscopeService).query("双鱼座", "", "today");
    }

    @Test
    void execute_acceptsBirthDate() {
        when(horoscopeService.query("", "1998-03-15", "week"))
                .thenReturn(HoroscopeOutcome.success("本周运势"));

        tool.execute("{\"birth_date\":\"1998-03-15\",\"type\":\"week\"}");

        verify(horoscopeService).query("", "1998-03-15", "week");
    }
}
