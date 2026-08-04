package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.exchange.ExchangeRateOutcome;
import com.example.demo.service.exchange.ExchangeRateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 汇率转换 Tool（ExchangeRate-API，免费无需 Key）。
 */
@Slf4j
@Component
public class ExchangeRateTool implements Tool {

    private final ExchangeRateService exchangeRateService;

    public ExchangeRateTool(ExchangeRateService exchangeRateService) {
        this.exchangeRateService = exchangeRateService;
    }

    @Override
    public String name() {
        return "exchange_rate";
    }

    @Override
    public String description() {
        return "实时汇率查询与换算。常用货币代码：CNY(人民币)/USD(美元)/EUR(欧元)/JPY(日元)/GBP(英镑)/HKD(港币)/KRW(韩元)。"
                + "不填 amount 默认查 1 单位汇率。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "from", Map.of("type", "string",
                                "description", "源货币代码，如 CNY、USD、EUR"),
                        "to", Map.of("type", "string",
                                "description", "目标货币代码"),
                        "amount", Map.of("type", "number",
                                "description", "金额，默认 1")),
                "required", List.of("from", "to"));
    }

    @Override
    public String execute(String input) {
        String from = ToolJson.field(input, "from", "");
        String to = ToolJson.field(input, "to", "");
        if (from.isBlank() || to.isBlank()) {
            return "错误：请提供源货币和目标货币代码（如 CNY、USD）";
        }
        double amount = parseAmount(ToolJson.field(input, "amount", "1"));

        log.info("ExchangeRateTool: {} → {} amount={}", from, to, amount);

        ExchangeRateOutcome outcome = exchangeRateService.convert(from, to, amount);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }

    private static double parseAmount(String raw) {
        try {
            double v = Double.parseDouble(raw.trim());
            return v > 0 ? v : 1;
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
