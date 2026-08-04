package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.liepin.LiepinCliClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 猎聘应聘方 Tool：通过官方 {@code liepin-cli} 搜索职位、查看简历、投递。
 */
@Slf4j
@Component
public class LiepinTool implements Tool {

    private static final String TOKEN_HINT =
            "请先在 https://www.liepin.com/mcp/server 生成 Token，"
                    + "并配置 LIEPIN_USER_TOKEN 或执行 liepin-cli auth setup";

    private final LiepinCliClient client;

    public LiepinTool(LiepinCliClient client) {
        this.client = client;
    }

    @Override
    public String name() {
        return "liepin";
    }

    @Override
    public String description() {
        return "猎聘求职（应聘方）：搜索职位、查看简历、投递。"
                + "action=search 搜职位（keyword 必填，可选 city/page）；"
                + "resume 查看当前用户简历；"
                + "apply 投递（job_id 与 job_kind 必填，须来自搜索结果且用户已明确确认）。"
                + "需本机已配置 LIEPIN_USER_TOKEN。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of(
                                "type", "string",
                                "enum", List.of("search", "resume", "apply"),
                                "description", "search 搜索职位 / resume 查看简历 / apply 投递"),
                        "keyword", Map.of(
                                "type", "string",
                                "description", "搜索关键词，如 Java开发（search 时必填）"),
                        "city", Map.of(
                                "type", "string",
                                "description", "城市，如 北京、杭州（search 时可选）"),
                        "page", Map.of(
                                "type", "integer",
                                "description", "页码，从 1 开始（search 时可选）"),
                        "job_id", Map.of(
                                "type", "string",
                                "description", "职位 ID（apply 时必填，来自搜索结果）"),
                        "job_kind", Map.of(
                                "type", "string",
                                "description", "职位类型编码（apply 时必填，来自搜索结果，禁止猜测）")),
                "required", List.of("action"));
    }

    @Override
    public String execute(String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数";
        }

        try {
            return switch (action) {
                case "search" -> search(input);
                case "resume" -> client.resumeGet();
                case "apply" -> apply(input);
                default -> "错误：不支持的操作 " + action + "，可选 search / resume / apply";
            };
        } catch (Exception e) {
            log.error("liepin-cli 调用失败 action={}: {}", action, e.getMessage());
            return formatError(e.getMessage());
        }
    }

    private String search(String input) throws Exception {
        String keyword = ToolJson.field(input, "keyword", "");
        if (keyword.isBlank()) {
            return "错误：搜索需要 keyword 参数";
        }
        String city = ToolJson.field(input, "city", "");
        Integer page = parsePage(ToolJson.field(input, "page", ""));
        return client.jobSearch(keyword, city, page);
    }

    private String apply(String input) throws Exception {
        String jobId = ToolJson.field(input, "job_id", "");
        String jobKind = ToolJson.field(input, "job_kind", "");
        if (jobId.isBlank()) {
            return "错误：投递需要 job_id 参数（须来自搜索结果）";
        }
        if (jobKind.isBlank()) {
            return "错误：投递需要 job_kind 参数（须来自搜索结果，禁止猜测）";
        }
        return client.jobApply(jobId, jobKind);
    }

    private static Integer parsePage(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int page = Integer.parseInt(raw.trim());
            return page > 0 ? page : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String formatError(String message) {
        if (message == null || message.isBlank()) {
            return "猎聘操作失败：" + TOKEN_HINT;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("token") || lower.contains("unauthorized") || lower.contains("未配置")) {
            return "猎聘认证失败：" + message + "。" + TOKEN_HINT;
        }
        return "猎聘操作失败：" + message;
    }
}
