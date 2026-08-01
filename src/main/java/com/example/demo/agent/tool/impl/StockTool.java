package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.stock.StockOutcome;
import com.example.demo.service.stock.StockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 股票行情 Tool（新浪财经免费接口）。
 */
@Slf4j
@Component
public class StockTool implements Tool {

    private final StockService stockService;

    public StockTool(StockService stockService) {
        this.stockService = stockService;
    }

    @Override
    public String name() {
        return "stock";
    }

    @Override
    public String description() {
        return "查询 A 股实时行情。输入股票代码（sh600519）或中文名（茅台、比亚迪、宁德时代）。"
                + "也支持查询指数：上证指数、深证成指、创业板指。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "code", Map.of("type", "string",
                                "description", "股票代码 sh600519 / sz000001 或中文名 茅台/比亚迪/宁德时代/上证指数")),
                "required", List.of("code"));
    }

    @Override
    public String execute(String input) {
        String code = ToolJson.field(input, "code", "");
        if (code.isBlank()) {
            return "错误：请输入股票代码或名称（如 茅台、sh600519、上证指数）";
        }

        log.info("StockTool: code={}", code);

        StockOutcome outcome = stockService.query(code);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }
}
