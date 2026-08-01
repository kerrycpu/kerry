package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.news.NewsOutcome;
import com.example.demo.service.news.NewsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 每日新闻 Tool。
 */
@Slf4j
@Component
public class NewsTool implements Tool {

    private final NewsService newsService;

    public NewsTool(NewsService newsService) {
        this.newsService = newsService;
    }

    @Override
    public String name() {
        return "news";
    }

    @Override
    public String description() {
        return "查询今日头条热搜榜。count 可选，默认 5 条，最大 10 条。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "count", Map.of("type", "integer",
                                "description", "返回条数，默认 5，最大 10")),
                "required", List.of());
    }

    @Override
    public String execute(String input) {
        int count = parseInt(ToolJson.field(input, "count", "5"), 5);

        log.info("NewsTool: 头条热搜榜 count={}", count);

        NewsOutcome outcome = newsService.query("", count);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        return outcome.text();
    }

    private static int parseInt(String raw, int defaultVal) {
        try {
            int v = Integer.parseInt(raw.trim());
            return v > 0 ? v : defaultVal;
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }
}
