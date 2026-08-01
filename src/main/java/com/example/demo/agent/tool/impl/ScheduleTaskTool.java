package com.example.demo.agent.tool.impl;

import com.example.demo.agent.scheduler.ScheduledJobService;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 定时任务管理 Tool。
 *
 * <p>LLM 通过此 Tool 创建/确认/列表/删除/重试用户的定时任务。</p>
 */
@Slf4j
@Component
public class ScheduleTaskTool implements Tool {

    private final ScheduledJobService service;

    /**
     * @param service 定时任务服务（延迟注入，避免与 {@link com.example.demo.agent.tool.ToolRegistry} 循环依赖）
     */
    public ScheduleTaskTool(@Lazy ScheduledJobService service) {
        this.service = service;
    }

    @Override
    public String name() {
        return "schedule_task";
    }

    @Override
    public String description() {
        return "管理用户的定时任务。"
                + "action=create 创建（返回确认提示，不入库）；"
                + "confirm 确认创建（用户说「确认」后调用）；"
                + "list 列出当前用户所有任务；"
                + "delete 删除（按ID）；"
                + "retry 重试已停用的任务（按ID）。"
                + "tool_name 可选: reminder(纯文本提醒)/weather/train_ticket/didi_ticket/news/stock 等。"
                + "cron_expr 格式: 分 时 日 月 周（5字段），如「0 8 * * *」=每天早上8点；一次性任务: 分 时 日 月（4字段），如「0 15 31 7」。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "action", Map.of(
                                "type", "string",
                                "enum", List.of("create", "confirm", "list", "delete", "retry"),
                                "description", "create/confirm/list/delete/retry"),
                        "cron_expr", Map.of(
                                "type", "string",
                                "description", "cron 表达式（create 时必填）"),
                        "tool_name", Map.of(
                                "type", "string",
                                "description", "执行的 tool 名（create 时必填）。reminder=纯文本提醒，其他如 weather/train_ticket/news/stock 等"),
                        "tool_input", Map.of(
                                "type", "string",
                                "description", "tool 入参 JSON（create 时可选，reminder 时为提醒文字）"),
                        "description", Map.of(
                                "type", "string",
                                "description", "任务描述，如「早间天气」"),
                        "job_type", Map.of(
                                "type", "string",
                                "enum", List.of("RECURRING", "ONCE"),
                                "description", "RECURRING=重复任务，ONCE=一次性任务"),
                        "id", Map.of(
                                "type", "integer",
                                "description", "任务 ID（delete/retry 时必填，如 [ID:5] 则传 5）")),
                "required", List.of("action"));
    }

    @Override
    public String execute(String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数";
        }
        // userId 从 input 无法获取，需要从 execute(userId, input) 进入
        return "错误：schedule_task 需要用户上下文，请重新发送消息";
    }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数（create/confirm/list/delete/retry）";
        }

        log.info("ScheduleTaskTool: action={} userId={}", action, userId);

        try {
            return switch (action) {
                case "create" -> service.create(
                        userId,
                        ToolJson.field(input, "cron_expr", ""),
                        ToolJson.field(input, "tool_name", "reminder"),
                        ToolJson.field(input, "tool_input", ""),
                        ToolJson.field(input, "description", ""),
                        ToolJson.field(input, "job_type", "RECURRING"));
                case "confirm" -> service.confirm(userId);
                case "list" -> service.listFormatted(userId);
                case "delete" -> {
                    long id = parseLong(ToolJson.field(input, "id", "0"));
                    if (id <= 0) yield "错误：delete 需要 id 参数（任务 ID，从列表中的 [ID:x] 获取）";
                    yield service.delete(userId, id);
                }
                case "retry" -> {
                    long id = parseLong(ToolJson.field(input, "id", "0"));
                    if (id <= 0) yield "错误：retry 需要 id 参数（任务 ID，从列表中的 [ID:x] 获取）";
                    yield service.retry(userId, id);
                }
                default -> "错误：不支持的操作 " + action;
            };
        } catch (Exception e) {
            log.error("ScheduleTaskTool 异常: {}", e.getMessage());
            return "错误：定时任务操作失败 — " + e.getMessage();
        }
    }

    private static long parseLong(String raw) {
        try { return Long.parseLong(raw.trim()); }
        catch (NumberFormatException e) { return 0; }
    }
}
