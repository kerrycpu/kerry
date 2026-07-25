package com.example.demo.agent.tool.impl;

import com.example.demo.service.search.SearchOutcome;
import com.example.demo.service.search.SearchResult;
import com.example.demo.service.search.SearchService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * SearchTool 联网搜索工具测试。
 */
class SearchToolTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-07-23T08:30:00Z"), ZoneId.of("Asia/Shanghai"));

    private final SearchService searchService = mock(SearchService.class);
    private final SearchTool tool = new SearchTool(searchService, FIXED_CLOCK);

    @Test
    void execute_returnsErrorWhenServiceFails() {
        when(searchService.search("今日新闻 2026年7月23日"))
                .thenReturn(SearchOutcome.failure("错误：联网搜索未配置，请设置 SERPER_API_KEY"));

        String result = tool.execute("{\"query\":\"今日新闻\"}");

        assertEquals("错误：联网搜索未配置，请设置 SERPER_API_KEY", result);
    }

    @Test
    void execute_appendsCurrentDateForTodayQuery() {
        when(searchService.search("今日新闻 2026年7月23日"))
                .thenReturn(SearchOutcome.success(List.of()));

        tool.execute("{\"query\":\"今日新闻\"}");

        verify(searchService).search("今日新闻 2026年7月23日");
    }

    @Test
    void execute_returnsNoResultHintWhenEmpty() {
        when(searchService.search("冷门词条xyz"))
                .thenReturn(SearchOutcome.success(List.of()));

        String result = tool.execute("冷门词条xyz");

        assertTrue(result.contains("未找到"));
        assertTrue(result.contains("冷门词条xyz"));
    }

    @Test
    void supports_blocksKaiqiuRelatedQueries() {
        assertFalse(tool.supports(null, "杭州最近有什么乒乓球积分赛"));
        assertFalse(tool.supports(null, "开球网查选手张三积分"));
        assertTrue(tool.supports(null, "今天有什么新闻"));
    }

    @Test
    void execute_formatsTopResults() {
        when(searchService.search(eq("OpenAI")))
                .thenReturn(SearchOutcome.success(List.of(
                        new SearchResult("标题A", "摘要A", "https://a.example"),
                        new SearchResult("标题B", "摘要B", "https://b.example")
                )));

        String result = tool.execute("{\"query\":\"OpenAI\"}");

        assertTrue(result.contains("标题A"));
        assertTrue(result.contains("摘要B"));
        assertTrue(result.contains("https://a.example"));
        assertTrue(result.contains("共 2 条"));
    }
}
