package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.search.SearchOutcome;
import com.example.demo.service.search.SearchResult;
import com.example.demo.service.search.SearchService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 联网搜索 Tool：LLM 调用时调 {@link SearchService} 获取实时信息。
 */
@Component
public class SearchTool implements Tool {

    private static final int MAX_RESULTS = 5;
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter SEARCH_DATE =
            DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA);
    private static final Pattern CALENDAR_DATE = Pattern.compile("\\d{4}年\\d{1,2}月\\d{1,2}日");

    private final SearchService searchService;
    private final Clock clock;

    /**
     * @param searchService 搜索服务
     * @param clock         系统时钟，用于「今天」类 query 补全实际日期
     */
    public SearchTool(SearchService searchService, Clock clock) {
        this.searchService = searchService;
        this.clock = clock;
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code web_search}
     */
    @Override
    public String name() {
        return "web_search";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "搜索互联网获取最新信息。当需要实时数据、你不确定的知识、时效性要求高的问题时调用。"
                + "开球网/乒乓球积分赛/ChinaTT/选手积分战绩请用 kaiqiu，不要用本工具。"
                + "输入搜索关键词或问题；涉及「今天/今日」时必须包含实际当前日期";
    }

    private static final Pattern KAIQIU_INTENT = Pattern.compile(
            "开球网|积分赛|chinatt|china\\s*tt|乒乓球.*?(赛|比赛|积分)|选手.*?(积分|战绩)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override
    public boolean supports(String userId, String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return true;
        }
        return !KAIQIU_INTENT.matcher(userMessage).find();
    }

    /**
     * {@inheritDoc}
     *
     * @return OpenAI Function Calling 参数 schema
     */
    @Override
    public Map<String, Object> parameters() {
        return Map.of(
            "type", "object",
            "properties", Map.of(
                "query", Map.of("type", "string", "description", "搜索关键词或问题")
            ),
            "required", java.util.List.of("query")
        );
    }

    /**
     * 执行联网搜索并格式化为 LLM 可读文本。
     *
     * @param input JSON 参数或纯文本关键词，如 {@code {"query":"今日新闻"}}
     * @return 搜索结果摘要；失败时返回以「错误：」开头的提示
     */
    @Override
    public String execute(String input) {
        String query = enrichQueryWithCurrentDate(ToolJson.field(input, "query"));
        SearchOutcome outcome = searchService.search(query);

        if (!outcome.ok()) {
            return outcome.errorMessage();
        }

        List<SearchResult> results = outcome.results();
        if (results.isEmpty()) {
            return "未找到与 \"" + query.trim() + "\" 相关的信息";
        }

        return results.stream()
                .limit(MAX_RESULTS)
                .map(r -> "标题：" + r.title() + "\n摘要：" + r.snippet() + "\n链接：" + r.url())
                .collect(Collectors.joining("\n\n",
                        "搜索 \"" + query.trim() + "\" 的结果（共 " + results.size()
                                + " 条，展示前 " + Math.min(results.size(), MAX_RESULTS) + " 条）：\n\n",
                        ""));
    }

    private String enrichQueryWithCurrentDate(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isBlank() || !mentionsToday(query) || CALENDAR_DATE.matcher(query).find()) {
            return query;
        }
        String today = ZonedDateTime.now(clock.withZone(SHANGHAI)).format(SEARCH_DATE);
        return query + " " + today;
    }

    private boolean mentionsToday(String query) {
        return query.contains("今天") || query.contains("今日")
                || query.contains("今晨") || query.contains("今晚") || query.contains("今早");
    }
}
