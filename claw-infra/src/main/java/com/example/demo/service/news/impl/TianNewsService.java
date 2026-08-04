package com.example.demo.service.news.impl;

import com.example.demo.service.news.NewsOutcome;
import com.example.demo.service.news.NewsService;
import com.example.demo.service.tian.TianApiClient;
import com.example.demo.service.tian.TianApiClient.TianApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 天行数据新闻简报实现。
 */
@Slf4j
@Service
public class TianNewsService implements NewsService {

    private final TianApiClient apiClient;

    public TianNewsService(TianApiClient apiClient) {
        this.apiClient = apiClient;
    }

    @Override
    public NewsOutcome query(String type, int count) {
        int limit = Math.max(1, Math.min(count <= 0 ? 5 : count, 10));
        log.info("新闻查询: type={} count={}", blankToDash(type), limit);

        try {
            var params = new java.util.LinkedHashMap<String, String>();
            params.put("num", String.valueOf(limit));

            JsonNode result = apiClient.call("toutiaohot", params);
            JsonNode newsList = result.path("list");
            if (!newsList.isArray() || newsList.isEmpty()) {
                return NewsOutcome.failure("暂无热搜");
            }

            StringBuilder sb = new StringBuilder();
            sb.append("【今日头条热搜榜】\n");
            int i = 1;
            for (JsonNode item : newsList) {
                String word = item.path("word").asText("无标题");
                int hotIndex = item.path("hotindex").asInt(0);
                sb.append(i++).append(". ").append(word);
                if (hotIndex > 0) {
                    sb.append("  🔥").append(formatHotIndex(hotIndex));
                }
                sb.append("\n");
                if (i > limit) break;
            }

            return NewsOutcome.success(sb.toString().trim());
        } catch (TianApiException e) {
            log.warn("新闻查询失败: {}", e.getMessage());
            return NewsOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("新闻查询异常: {}", e.getMessage());
            return NewsOutcome.failure("新闻查询暂时不可用：" + e.getMessage());
        }
    }

    private static String formatHotIndex(int hot) {
        if (hot >= 1_000_000) return String.format("%.1fM", hot / 1_000_000.0);
        if (hot >= 1_000) return String.format("%.1fK", hot / 1_000.0);
        return String.valueOf(hot);
    }

    private static String mapType(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.trim()) {
            case "国内" -> "guonei";
            case "国际" -> "guoji";
            case "科技" -> "keji";
            case "体育" -> "tiyu";
            case "财经" -> "caijing";
            default -> "";
        };
    }

    private static String mapTypeLabel(String raw) {
        if (raw == null || raw.isBlank()) return "国内";
        return switch (raw.trim()) {
            case "国内", "guonei" -> "国内";
            case "国际", "guoji" -> "国际";
            case "科技", "keji" -> "科技";
            case "体育", "tiyu" -> "体育";
            case "财经", "caijing" -> "财经";
            default -> raw.trim();
        };
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value.trim();
    }
}
