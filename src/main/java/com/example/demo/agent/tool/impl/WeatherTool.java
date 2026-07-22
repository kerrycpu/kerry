package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.service.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * 天气查询 Tool：LLM 调用时调 WeatherService 查心知天气 API，结果回 LLM 组织自然语言。
 */
@Component
@RequiredArgsConstructor
public class WeatherTool implements Tool {

    private static final Set<String> WEATHER_INTENT_WORDS = Set.of(
            "天气", "气温", "温度", "多少度", "下雨", "降雨", "湿度",
            "风速", "风力", "冷不冷", "热不热", "冷吗", "热吗",
            "穿什么", "带伞", "weather", "temperature", "rain");

    private final WeatherService weatherService;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code weather}
     */
    @Override
    public String name() {
        return "weather";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "查询指定城市的天气，输入城市名（如 北京、上海、Tokyo），返回温度、天气状况、湿度、风速";
    }

    @Override
    public java.util.Map<String, Object> parameters() {
        return java.util.Map.of(
            "type", "object",
            "properties", java.util.Map.of(
                "city", java.util.Map.of("type", "string", "description", "城市名称，如 北京、上海")
            ),
            "required", java.util.List.of("city")
        );
    }

    /**
     * 查询指定城市天气。
     *
     * @param input 城市名
     * @return 格式化天气文本或错误提示
     */
    @Override
    public String execute(String input) {
        return weatherService.getWeather(input.trim());
    }

    /**
     * 判断用户消息是否包含天气查询意图（排除 Tool 元问题）。
     *
     * @param userMessage 用户消息文本
     * @return 含天气意图时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return false;
        }
        if (ToolMetaSupport.isMetaToolInquiry(userMessage)) {
            return false;
        }
        String normalized = userMessage.toLowerCase(Locale.ROOT);
        return WEATHER_INTENT_WORDS.stream().anyMatch(normalized::contains);
    }

}
