package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.feishu.FeishuMcpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书协作 Tool：日历/任务/OKR/即时消息。
 */
@Slf4j
@Component
public class FeishuCollabTool implements Tool {

    private final FeishuMcpClient mcpClient;
    private final ObjectMapper objectMapper;

    public FeishuCollabTool(FeishuMcpClient mcpClient, ObjectMapper objectMapper) {
        this.mcpClient = mcpClient;
        this.objectMapper = objectMapper;
    }

    @Override public String name() { return "feishu_collab"; }

    @Override
    public String description() {
        return "飞书协作：日历（创建/查询/修改日程）、任务（创建/完成/删除）、"
                + "OKR（查看/更新进度）、即时消息（搜索用户/群并发送消息）。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        // 日历
                        "list_calendars", "list_events", "create_event",
                        "update_event", "delete_event", "check_freebusy",
                        // 任务
                        "list_tasks", "create_task", "complete_task", "delete_task",
                        // OKR
                        "list_okrs", "get_okr_detail", "update_okr_progress",
                        // 消息
                        "send_to_user", "send_to_group", "send_message",
                        "send_rich_post", "send_image", "send_file"
                ),
                "description", "操作类型"));
        // 日历
        props.put("calendar_id", Map.of("type", "string", "description", "日历 ID（primary 为个人日历）"));
        props.put("event_id", Map.of("type", "string", "description", "日程 ID（update/delete_event 时必填）"));
        props.put("summary", Map.of("type", "string", "description", "日程/任务标题"));
        props.put("start_time", Map.of("type", "string", "description", "开始时间 ISO 格式"));
        props.put("end_time", Map.of("type", "string", "description", "结束时间 ISO 格式"));
        props.put("calendar_id", Map.of("type", "string", "description", "日历 ID"));
        // 任务
        props.put("task_id", Map.of("type", "string", "description", "任务 ID"));
        // OKR
        props.put("period_id", Map.of("type", "string", "description", "OKR 周期 ID"));
        // 消息
        props.put("target_name", Map.of("type", "string", "description", "用户/群名称"));
        props.put("chat_id", Map.of("type", "string", "description", "聊天 ID"));
        props.put("message", Map.of("type", "string", "description", "消息内容"));
        props.put("image_path", Map.of("type", "string", "description", "图片本地路径"));
        props.put("file_path", Map.of("type", "string", "description", "文件本地路径"));
        return Map.of("type", "object", "properties", props, "required", List.of("action"));
    }

    @Override public String execute(String input) { return execute(null, input); }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) return "错误：缺少 action";

        try {
            return switch (action) {
                // ── 日历 ──
                case "list_calendars" -> call("list_calendars", "{}");
                case "list_events" -> call("list_calendar_events",
                        obj().put("calendar_id", calendarId(input))
                                .put("start_time", f(input, "start_time"))
                                .put("end_time", f(input, "end_time")));
                case "create_event" -> call("create_calendar_event",
                        obj().put("calendar_id", calendarId(input))
                                .put("summary", f(input, "summary"))
                                .put("start_time", f(input, "start_time"))
                                .put("end_time", f(input, "end_time")));
                case "update_event" -> call("update_calendar_event",
                        obj().put("calendar_id", calendarId(input))
                                .put("event_id", eventId(input))
                                .put("summary", f(input, "summary")));
                case "delete_event" -> call("delete_calendar_event",
                        obj().put("calendar_id", calendarId(input))
                                .put("event_id", eventId(input)));
                case "check_freebusy" -> call("get_freebusy",
                        obj().put("start_time", f(input, "start_time"))
                                .put("end_time", f(input, "end_time")));
                // ── 任务 ──
                case "list_tasks" -> call("list_tasks", "{}");
                case "create_task" -> call("create_task",
                        obj().put("summary", f(input, "summary")));
                case "complete_task" -> call("complete_task",
                        obj().put("task_guid", f(input, "task_id")));
                case "delete_task" -> call("delete_task",
                        obj().put("task_guid", f(input, "task_id")));
                // ── OKR ──
                case "list_okrs" -> call("list_user_okrs",
                        obj().set("period_ids",
                                objectMapper.createArrayNode().add(f(input, "period_id"))));
                case "get_okr_detail" -> call("get_okrs",
                        obj().set("okr_ids",
                                objectMapper.createArrayNode().add(f(input, "task_id"))));
                case "update_okr_progress" -> call("create_okr_progress_record",
                        obj().put("target_id", f(input, "task_id"))
                                .put("target_type", 1)
                                .put("content_text", f(input, "message")));
                // ── 消息 ──
                case "send_to_user" -> call("send_to_user",
                        obj().put("name", f(input, "target_name"))
                                .put("text", f(input, "message")));
                case "send_to_group" -> call("send_to_group",
                        obj().put("name", f(input, "target_name"))
                                .put("text", f(input, "message")));
                case "send_message" -> call("send_as_user",
                        obj().put("chat_id", f(input, "chat_id"))
                                .put("text", f(input, "message")));
                case "send_rich_post" -> call("send_post_as_user",
                        obj().put("chat_id", f(input, "chat_id"))
                                .put("title", f(input, "summary"))
                                .put("content", f(input, "message")));
                case "send_image" -> call("send_image_as_user",
                        obj().put("image_path", f(input, "image_path")));
                case "send_file" -> call("send_file_as_user",
                        obj().put("file_path", f(input, "file_path")));
                default -> "错误：不支持的操作 " + action;
            };
        } catch (Exception e) {
            log.error("FeishuCollabTool 异常: {}", e.getMessage());
            return "错误：飞书协作操作失败 — " + e.getMessage();
        }
    }

    @Override public boolean supports(String userId, String userMessage) { return mcpClient.isConfigured(); }

    private String call(String tool, String args) {
        String result = mcpClient.callTool(tool, args);
        return result != null ? result : "（无返回内容）";
    }
    private String call(String tool, ObjectNode args) { return call(tool, args.toString()); }
    private ObjectNode obj() { return objectMapper.createObjectNode(); }
    private String f(String input, String name) { return ToolJson.field(input, name, ""); }

    private static String calendarId(String input) {
        String id = ToolJson.field(input, "calendar_id", "");
        return id.isBlank() ? "primary" : id;
    }

    private static String eventId(String input) {
        String id = ToolJson.field(input, "event_id", "");
        if (!id.isBlank()) {
            return id;
        }
        return ToolJson.field(input, "task_id", "");
    }
}
