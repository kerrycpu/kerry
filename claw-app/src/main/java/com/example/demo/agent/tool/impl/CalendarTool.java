package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.calendar.CalendarOutcome;
import com.example.demo.service.calendar.CalendarService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 万年历 Tool。
 */
@Slf4j
@Component
public class CalendarTool implements Tool {

    private final CalendarService calendarService;

    public CalendarTool(CalendarService calendarService) {
        this.calendarService = calendarService;
    }

    @Override
    public String name() {
        return "calendar";
    }

    @Override
    public String description() {
        return "万年历：查询指定日期的农历、节假日、宜忌、生肖。输入日期 yyyy-MM-dd 或 今天/明天。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "date", Map.of("type", "string",
                                "description", "日期 yyyy-MM-dd，或「今天」「明天」")),
                "required", List.of("date"));
    }

    @Override
    public String execute(String input) {
        String date = ToolJson.field(input, "date", "");
        if (date.isBlank()) {
            return "错误：请提供日期（yyyy-MM-dd 或 今天/明天）";
        }

        log.info("CalendarTool: date={}", date);

        CalendarOutcome outcome = calendarService.query(date);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }
}
