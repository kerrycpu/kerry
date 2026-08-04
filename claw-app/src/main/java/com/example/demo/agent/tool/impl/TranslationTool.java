package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.translation.TranslationOutcome;
import com.example.demo.service.translation.TranslationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 翻译 Tool（百度翻译 API）。
 */
@Slf4j
@Component
public class TranslationTool implements Tool {

    private final TranslationService translationService;

    public TranslationTool(TranslationService translationService) {
        this.translationService = translationService;
    }

    @Override
    public String name() {
        return "translation";
    }

    @Override
    public String description() {
        return "中英互译。from/to 语言代码：auto(自动)/zh(中文)/en(英文)/ja(日文)/ko(韩文)等 28 种。"
                + "不传 from 自动检测，不传 to 默认英文。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "text", Map.of("type", "string",
                                "description", "待翻译文本，最大 6000 字符"),
                        "from", Map.of("type", "string",
                                "description", "源语言代码，默认 auto 自动检测"),
                        "to", Map.of("type", "string",
                                "description", "目标语言代码，如 en/zh/ja/ko，默认 en")),
                "required", List.of("text"));
    }

    @Override
    public String execute(String input) {
        String text = ToolJson.field(input, "text", "");
        if (text.isBlank()) {
            return "错误：请输入待翻译文本";
        }
        String from = ToolJson.field(input, "from", "auto");
        String to = ToolJson.field(input, "to", "en");

        log.info("TranslationTool: from={} to={} textLen={}", from, to, text.length());

        TranslationOutcome outcome = translationService.translate(text, from, to);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }
}
