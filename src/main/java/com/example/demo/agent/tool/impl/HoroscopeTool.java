package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.horoscope.HoroscopeOutcome;
import com.example.demo.service.horoscope.HoroscopeService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 星座运势 Tool：调用极速数据星座运势 API。
 */
@Component
public class HoroscopeTool implements Tool {

    private final HoroscopeService horoscopeService;

    /**
     * @param horoscopeService 星座运势服务
     */
    public HoroscopeTool(HoroscopeService horoscopeService) {
        this.horoscopeService = horoscopeService;
    }

    @Override
    public String name() {
        return "horoscope";
    }

    @Override
    public String description() {
        return "查询星座运势。用户问星座、运势、今日/本周/本月运程时调用。"
                + "sign（如 白羊座）与 birth_date 二选一；type=today|tomorrow|week|month|year，默认 today。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "sign", Map.of(
                                "type", "string",
                                "description", "星座名，如 白羊座、双鱼"),
                        "birth_date", Map.of(
                                "type", "string",
                                "description", "出生日期 yyyy-MM-dd，用于推算星座"),
                        "fortune_type", Map.of(
                                "type", "string",
                                "enum", List.of("today", "tomorrow", "week", "month", "year"),
                                "description", "运势类型，默认 today")
                ),
                "required", List.of()
        );
    }

    @Override
    public String execute(String input) {
        String sign = ToolJson.field(input, "sign", "");
        String birthDate = ToolJson.field(input, "birth_date", "");
        String fortuneType = resolveFortuneType(input);
        HoroscopeOutcome outcome = horoscopeService.query(sign, birthDate, fortuneType);
        return outcome.ok() ? outcome.text() : outcome.errorMessage();
    }

    private static String resolveFortuneType(String input) {
        String fortuneType = ToolJson.field(input, "fortune_type", "");
        if (!fortuneType.isBlank()) {
            return fortuneType;
        }
        String type = ToolJson.field(input, "type", "");
        if (!type.isBlank()) {
            return type;
        }
        return "today";
    }
}
