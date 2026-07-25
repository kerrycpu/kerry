package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.amap.AmapOutcome;
import com.example.demo.service.amap.AmapService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 高德地图 Tool：地点搜索、地址解析、驾车路线。
 */
@Component
public class AmapTool implements Tool {

    private static final int DEFAULT_LIMIT = 5;

    private final AmapService amapService;

    /**
     * @param amapService 高德地图服务
     */
    public AmapTool(AmapService amapService) {
        this.amapService = amapService;
    }

    @Override
    public String name() {
        return "amap";
    }

    @Override
    public String description() {
        return "高德地图服务。"
                + "action=search 搜地点/POI（keywords 必填，city 可选）；"
                + "geocode 地址转坐标（address 必填）；"
                + "route 驾车路线（origin/destination 必填，可为地址或经度,纬度）。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of(
                                "type", "string",
                                "enum", List.of("search", "geocode", "route"),
                                "description", "search|geocode|route"),
                        "keywords", Map.of("type", "string", "description", "POI 关键词，action=search 时必填"),
                        "address", Map.of("type", "string", "description", "地址，action=geocode 时必填"),
                        "city", Map.of("type", "string", "description", "城市范围，如 北京、武汉"),
                        "origin", Map.of("type", "string", "description", "起点，action=route 时必填"),
                        "destination", Map.of("type", "string", "description", "终点，action=route 时必填"),
                        "limit", Map.of("type", "integer", "description", "search 时最多返回条数，默认 5")
                ),
                "required", List.of("action")
        );
    }

    @Override
    public String execute(String input) {
        String action = ToolJson.field(input, "action").toLowerCase(Locale.ROOT);
        return switch (action) {
            case "search" -> runSearch(input);
            case "geocode" -> runGeocode(input);
            case "route" -> runRoute(input);
            default -> "错误：action 仅支持 search、geocode、route";
        };
    }

    private String runSearch(String input) {
        String keywords = ToolJson.field(input, "keywords", "");
        if (keywords.isBlank()) {
            return AmapOutcome.failure("search 需提供 keywords").errorMessage();
        }
        String city = ToolJson.field(input, "city", "");
        int limit = parseLimit(ToolJson.field(input, "limit", ""));
        AmapOutcome outcome = amapService.searchPoi(keywords, city, limit);
        return format(outcome);
    }

    private String runGeocode(String input) {
        String address = ToolJson.field(input, "address", "");
        if (address.isBlank()) {
            return AmapOutcome.failure("geocode 需提供 address").errorMessage();
        }
        String city = ToolJson.field(input, "city", "");
        AmapOutcome outcome = amapService.geocode(address, city);
        return format(outcome);
    }

    private String runRoute(String input) {
        String origin = ToolJson.field(input, "origin", "");
        String destination = ToolJson.field(input, "destination", "");
        if (origin.isBlank() || destination.isBlank()) {
            return AmapOutcome.failure("route 需提供 origin 和 destination").errorMessage();
        }
        AmapOutcome outcome = amapService.drivingRoute(origin, destination);
        return format(outcome);
    }

    private static String format(AmapOutcome outcome) {
        return outcome.ok() ? outcome.text() : outcome.errorMessage();
    }

    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_LIMIT;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : DEFAULT_LIMIT;
        } catch (NumberFormatException e) {
            return DEFAULT_LIMIT;
        }
    }
}
