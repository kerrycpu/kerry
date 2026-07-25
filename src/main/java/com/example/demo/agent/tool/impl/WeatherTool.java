package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 天气查询 Tool：LLM 调用时调 WeatherService 查心知天气 API，结果回 LLM 组织自然语言。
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
    public Map<String, Object> parameters() {
        return Map.of(
            "type", "object",
            "properties", Map.of(
                "city", Map.of("type", "string", "description", "城市名称，如 北京、上海")
            ),
            "required", java.util.List.of("city")
        );
    }

    @Override
    public String execute(String input) {
        return weatherService.getWeather(ToolJson.field(input, "city"));
    }
}
