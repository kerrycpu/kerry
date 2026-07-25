package com.example.demo.agent.tool.impl;

import com.example.demo.service.weather.WeatherService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * WeatherTool 测试（Function Calling 模式下由 LLM 选工具，supports 默认始终为 true）。
 */
class WeatherToolTest {

    private final WeatherTool tool = new WeatherTool(mock(WeatherService.class));

    @Test
    void exposesToLlmByDefault() {
        assertTrue(tool.supports("今天武汉天气怎么样"));
        assertTrue(tool.supports("杭州会下雨吗"));
        assertTrue(tool.supports("北京现在多少度"));
        assertTrue(tool.supports("Weather in Shanghai"));
        assertTrue(tool.supports("高桥云岗离西湖有多远"));
        assertTrue(tool.supports("没有天气查询的tool吗"));
    }
}
