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
 * 飞书多维表格 Tool。
 */
@Slf4j
@Component
public class FeishuBitableTool implements Tool {

    private final FeishuMcpClient mcpClient;
    private final ObjectMapper objectMapper;

    public FeishuBitableTool(FeishuMcpClient mcpClient, ObjectMapper objectMapper) {
        this.mcpClient = mcpClient;
        this.objectMapper = objectMapper;
    }

    @Override public String name() { return "feishu_bitable"; }

    @Override
    public String description() {
        return "飞书多维表格操作：管理表格应用、数据表、字段、视图，增删改查记录，上传附件。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        "manage_app", "manage_table", "manage_field",
                        "manage_view", "query_records", "create_record",
                        "update_record", "delete_record", "upload_attachment"
                ),
                "description", "操作类型"));
        props.put("app_token", Map.of("type", "string", "description", "多维表格应用 Token/ID"));
        props.put("table_id", Map.of("type", "string", "description", "数据表 ID"));
        props.put("field_id", Map.of("type", "string", "description", "字段 ID"));
        props.put("view_id", Map.of("type", "string", "description", "视图 ID"));
        props.put("record_id", Map.of("type", "string", "description", "记录 ID"));
        props.put("name", Map.of("type", "string", "description", "表/字段/视图名称"));
        props.put("type", Map.of("type", "string", "description", "字段类型（如 text/number/date）"));
        props.put("fields", Map.of("type", "string", "description", "记录字段 JSON，如 {\"日期\":\"2026-07-31\",\"金额\":120}"));
        props.put("file_path", Map.of("type", "string", "description", "要上传的附件路径"));
        props.put("sub_action", Map.of("type", "string",
                "enum", List.of("create", "update", "delete", "get", "list", "search"),
                "description", "子操作类型（manage 类 action 必填）"));
        return Map.of("type", "object", "properties", props, "required", List.of("action", "app_token"));
    }

    @Override public String execute(String input) { return execute(null, input); }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) return "错误：缺少 action";

        try {
            return switch (action) {
                case "manage_app" -> call("manage_bitable_app",
                        obj().put("app_token", f(input, "app_token"))
                                .put("action", f(input, "sub_action"))
                                .put("name", f(input, "name")));
                case "manage_table" -> call("manage_bitable_table",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("action", f(input, "sub_action"))
                                .put("name", f(input, "name")));
                case "manage_field" -> call("manage_bitable_field",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("field_id", f(input, "field_id"))
                                .put("action", f(input, "sub_action"))
                                .put("name", f(input, "name"))
                                .put("type", f(input, "type")));
                case "manage_view" -> call("manage_bitable_view",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("view_id", f(input, "view_id"))
                                .put("action", f(input, "sub_action"))
                                .put("name", f(input, "name")));
                case "query_records" -> call("manage_bitable_record",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("action", "search"));
                case "create_record" -> {
                    String fields = f(input, "fields");
                    ObjectNode o = obj().put("app_token", f(input, "app_token"))
                            .put("table_id", f(input, "table_id"))
                            .put("action", "create");
                    if (!fields.isBlank()) o.set("fields", objectMapper.readTree(fields));
                    yield call("manage_bitable_record", o);
                }
                case "update_record" -> {
                    String fields = f(input, "fields");
                    ObjectNode o = obj().put("app_token", f(input, "app_token"))
                            .put("table_id", f(input, "table_id"))
                            .put("record_id", f(input, "record_id"))
                            .put("action", "update");
                    if (!fields.isBlank()) o.set("fields", objectMapper.readTree(fields));
                    yield call("manage_bitable_record", o);
                }
                case "delete_record" -> call("manage_bitable_record",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("record_id", f(input, "record_id"))
                                .put("action", "delete"));
                case "upload_attachment" -> call("upload_bitable_attachment",
                        obj().put("app_token", f(input, "app_token"))
                                .put("table_id", f(input, "table_id"))
                                .put("file_path", f(input, "file_path")));
                default -> "错误：不支持的操作 " + action;
            };
        } catch (Exception e) {
            log.error("FeishuBitableTool 异常: {}", e.getMessage());
            return "错误：多维表格操作失败 — " + e.getMessage();
        }
    }

    @Override public boolean supports(String userId, String userMessage) { return mcpClient.isConfigured(); }

    private String call(String tool, ObjectNode args) {
        String result = mcpClient.callTool(tool, args.toString());
        return result != null ? result : "（无返回内容）";
    }
    private ObjectNode obj() { return objectMapper.createObjectNode(); }
    private String f(String input, String name) { return ToolJson.field(input, name, ""); }
}
