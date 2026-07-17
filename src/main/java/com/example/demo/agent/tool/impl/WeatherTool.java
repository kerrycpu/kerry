package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 天气查询工具
 */
@Component
@RequiredArgsConstructor
public class WeatherTool implements Tool {

    private final WeatherService weatherService;

    @Override
    public String name() {
        return "weather";
    }

    @Override
    public String description() {
        return "查询指定城市的天气，输入城市名（如 北京、上海、Tokyo），返回温度、天气状况、湿度、风速";
    }

    @Override
    public String execute(String input) {
        return weatherService.getWeather(input.trim());
    }

}
