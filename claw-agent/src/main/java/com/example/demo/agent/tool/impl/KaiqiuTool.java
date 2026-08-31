package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.kaiqiu.KaiqiuOutcome;
import com.example.demo.service.kaiqiu.KaiqiuService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 开球网乒乓球积分赛 Tool：查赛事、选手积分与战绩。
 */
@Component
public class KaiqiuTool implements Tool {

    private final KaiqiuService kaiqiuService;

    /**
     * @param kaiqiuService 开球网查询服务
     */
    public KaiqiuTool(KaiqiuService kaiqiuService) {
        this.kaiqiuService = kaiqiuService;
    }

    @Override
    public String name() {
        return "kaiqiu";
    }

    @Override
    public String description() {
        return "开球网乒乓球积分赛查询（官方 API 实时数据）。"
                + "用户问积分赛、开球网比赛、ChinaTT 积分、选手战绩时调用；不要用 web_search 替代。"
                + "action=list 查赛事列表（city 必填，取用户提到的城市）；detail 查赛事详情（match_id 必填）；"
                + "player_search 搜选手；player_score 查积分（player_name 必填）；"
                + "player_record 查战绩（player_name 必填）。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of(
                                "type", "string",
                                "enum", List.of(
                                        "list", "detail", "player_search",
                                        "player_score", "player_record"),
                                "description", "list|detail|player_search|player_score|player_record"),
                        "city", Map.of(
                                "type", "string",
                                "description", "城市名，如 杭州、武汉（action=list 时必填）"),
                        "match_id", Map.of(
                                "type", "string",
                                "description", "赛事 ID，detail 时必填"),
                        "player_name", Map.of(
                                "type", "string",
                                "description", "选手比赛用名"),
                        "keyword", Map.of(
                                "type", "string",
                                "description", "搜索关键词，player_search 时可用（等同 player_name）"),
                        "page", Map.of(
                                "type", "integer",
                                "description", "页码，默认 1")
                ),
                "required", List.of("action")
        );
    }

    /** kaiqiu 成功后禁止再调 web_search，避免 LLM 忽略 kaiqiu 结果又去搜。 */
    @Override
    public java.util.List<String> blocksOtherToolsOnSuccess() {
        return java.util.List.of("web_search");
    }

    @Override
    public String execute(String input) {
        String action = ToolJson.field(input, "action", "list").trim().toLowerCase();
        int page = parsePage(input);

        KaiqiuOutcome outcome = switch (action) {
            case "list" -> kaiqiuService.listMatches(
                    ToolJson.field(input, "city", ""), page);
            case "detail" -> kaiqiuService.getMatchDetail(
                    ToolJson.field(input, "match_id", ""));
            case "player_search" -> kaiqiuService.searchPlayer(
                    resolveKeyword(input), page);
            case "player_score" -> kaiqiuService.getPlayerScore(
                    resolvePlayerName(input));
            case "player_record" -> kaiqiuService.getPlayerRecord(
                    resolvePlayerName(input), page);
            default -> KaiqiuOutcome.failure("未知 action: " + action);
        };
        return outcome.ok() ? outcome.text() : outcome.errorMessage();
    }

    private static String resolveKeyword(String input) {
        String keyword = ToolJson.field(input, "keyword", "");
        if (!keyword.isBlank()) {
            return keyword;
        }
        return resolvePlayerName(input);
    }

    private static String resolvePlayerName(String input) {
        String name = ToolJson.field(input, "player_name", "");
        if (!name.isBlank()) {
            return name;
        }
        return ToolJson.field(input, "keyword", "");
    }

    private static int parsePage(String input) {
        String raw = ToolJson.field(input, "page", "1");
        try {
            return Math.max(Integer.parseInt(raw.trim()), 1);
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
