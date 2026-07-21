package com.example.demo.agent.tool.impl;

import com.example.demo.service.weather.WeatherService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * WeatherTool 天气查询意图识别测试。
 */
class WeatherToolTest {

    private final WeatherTool tool = new WeatherTool(mock(WeatherService.class));

    /**
     * 应识别天气相关意图。
     */
    @Test
    void acceptsWeatherIntent() {
        assertTrue(tool.supports("今天武汉天气怎么样"));
        assertTrue(tool.supports("杭州会下雨吗"));
        assertTrue(tool.supports("北京现在多少度"));
        assertTrue(tool.supports("Weather in Shanghai"));
    }

    /**
     * 应拒绝无关地理位置问题。
     */
    @Test
    void rejectsUnrelatedLocationQuestions() {
        assertFalse(tool.supports("高桥云岗离西湖有多远"));
        assertFalse(tool.supports("杭州有哪些景点"));
        assertFalse(tool.supports("从南京到上海怎么走"));
    }

    /**
     * 应拒绝工具元信息类问题。
     */
    @Test
    void rejectsToolMetaQuestions() {
        assertFalse(tool.supports("没有天气查询的tool吗"));
        assertFalse(tool.supports("有没有 weather 这个工具"));
    }
}
