package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 滴滴打车 MCP 工具（占位实现）。
 *
 * <p>当前返回模拟数据，后续接入滴滴 MCP 端点后替换。</p>
 */
@Slf4j
@Component
public class DidiTool implements Tool {

    @Override
    public String name() { return "didi"; }

    @Override
    public String description() {
        return "滴滴打车：预估行程价格和时间。参数：city（城市名）";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "city", Map.of("type", "string", "description", "城市名")
                ),
                "required", java.util.List.of("city")
        );
    }

    @Override
    public String execute(String input) {
        String city = ToolJson.field(input, "city", "");
        if (city.isBlank()) {
            return "错误：请提供城市名";
        }

        log.info("滴滴打车查询（占位）: city={}", city);
        return """
                滴滴打车预估（占位数据——待接入 MCP）：
                - 快车：起步价 ¥12，每公里 ¥2.3
                - 专车：起步价 ¥18，每公里 ¥3.5
                - 市内短途（3km）预估：快车 ¥18-22，专车 ¥28-35
                - 等待时间：约 3-8 分钟
                注：以上为模拟数据，实际价格以滴滴 App 为准。""";
    }

    @Override
    public String execute(String userId, String input) {
        return execute(input);
    }
}
