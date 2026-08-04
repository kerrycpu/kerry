package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.feishu.FeishuMcpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书管理 Tool：通讯录/群管理/消息读取/诊断。
 *
 * <p>默认关闭，需配置 {@code feishu.admin.enabled=true} 才暴露给 LLM。</p>
 */
@Slf4j
@Component
public class FeishuAdminTool implements Tool {

    private final FeishuMcpClient mcpClient;
    private final ObjectMapper objectMapper;
    private final boolean adminEnabled;

    public FeishuAdminTool(FeishuMcpClient mcpClient, ObjectMapper objectMapper,
                           @Value("${feishu.admin.enabled:false}") boolean adminEnabled) {
        this.mcpClient = mcpClient;
        this.objectMapper = objectMapper;
        this.adminEnabled = adminEnabled;
    }

    @Override public String name() { return "feishu_admin"; }

    @Override
    public String description() {
        return "飞书管理操作：搜索通讯录、管理群成员、读取消息历史、"
                + "以机器人身份发消息/表情回复、检查认证状态。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        "search_contacts", "get_user",
                        "list_chats", "list_members", "manage_members",
                        "read_messages", "send_as_bot", "reply_message",
                        "add_reaction", "check_auth"
                ),
                "description", "操作类型"));
        props.put("keyword", Map.of("type", "string", "description", "搜索关键词（用户名/群名）"));
        props.put("user_id", Map.of("type", "string", "description", "用户 ID"));
        props.put("chat_id", Map.of("type", "string", "description", "群聊 ID"));
        props.put("message_id", Map.of("type", "string", "description", "消息 ID"));
        props.put("message", Map.of("type", "string", "description", "消息内容"));
        props.put("member_id", Map.of("type", "string", "description", "成员 ID"));
        props.put("sub_action", Map.of("type", "string",
                "enum", List.of("add", "remove"),
                "description", "管理操作类型（manage_members 时必填）"));
        return Map.of("type", "object", "properties", props, "required", List.of("action"));
    }

    @Override public String execute(String input) { return execute(null, input); }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) return "错误：缺少 action";

        try {
            return switch (action) {
                case "search_contacts" -> call("search_contacts",
                        obj().put("keyword", f(input, "keyword")));
                case "get_user" -> call("get_user_info",
                        obj().put("user_id", f(input, "user_id")));
                case "list_chats" -> call("list_chats", "{}");
                case "list_members" -> call("list_members",
                        obj().put("chat_id", f(input, "chat_id")));
                case "manage_members" -> call("manage_members",
                        obj()
                                .put("chat_id", f(input, "chat_id"))
                                .set("member_ids",
                                        objectMapper.createArrayNode().add(f(input, "member_id")))
                                .put("action", f(input, "sub_action")));
                case "read_messages" -> call("read_messages",
                        obj().put("chat_id", f(input, "chat_id")));
                case "send_as_bot" -> call("send_message_as_bot",
                        obj().put("chat_id", f(input, "chat_id"))
                                .put("text", f(input, "message")));
                case "reply_message" -> call("reply_message",
                        obj().put("message_id", f(input, "message_id"))
                                .put("text", f(input, "message")));
                case "add_reaction" -> call("add_reaction",
                        obj().put("message_id", f(input, "message_id"))
                                .put("emoji_type", field(input, "message", "+1")));
                case "check_auth" -> call("get_login_status", "{}");
                default -> "错误：不支持的操作 " + action;
            };
        } catch (Exception e) {
            log.error("FeishuAdminTool 异常: {}", e.getMessage());
            return "错误：飞书管理操作失败 — " + e.getMessage();
        }
    }

    /** 需要同时满足：飞书已配置 + admin 开关打开。 */
    @Override
    public boolean supports(String userId, String userMessage) {
        return mcpClient.isConfigured() && adminEnabled;
    }

    private static String field(String input, String name, String defaultVal) {
        String v = ToolJson.field(input, name, "");
        return v.isBlank() ? defaultVal : v;
    }

    private String call(String tool, String args) {
        String result = mcpClient.callTool(tool, args);
        return result != null ? result : "（无返回内容）";
    }
    private String call(String tool, ObjectNode args) { return call(tool, args.toString()); }
    private ObjectNode obj() { return objectMapper.createObjectNode(); }
    private String f(String input, String name) { return ToolJson.field(input, name, ""); }
}
