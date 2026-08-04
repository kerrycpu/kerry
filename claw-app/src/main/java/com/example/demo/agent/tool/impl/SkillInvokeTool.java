package com.example.demo.agent.tool.impl;

import com.example.demo.agent.skill.SkillInvokeService;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 启动多轮 Skill 工作流（麦当劳绑定/点餐、滴滴叫车、出行规划等）。
 *
 * <p>只读查询仍用 {@code mcdonalds_query} 等单步 Tool；写操作与多轮交互走本 Tool。</p>
 */
@Component
public class SkillInvokeTool implements Tool {

    private static final Set<String> MCD_ACTIONS = Set.of(
            "bind", "order", "coupons", "points", "query_order", "continue");
    private static final Set<String> DIDI_ACTIONS = Set.of(
            "estimate", "list_orders", "query_order", "cancel", "continue");
    private static final Set<String> TRAVEL_ACTIONS = Set.of("plan", "continue");

    private final SkillInvokeService skillInvokeService;

    /**
     * @param skillInvokeService Skill 启动服务（延迟注入，避免与 ToolRegistry 循环依赖）
     */
    public SkillInvokeTool(@Lazy SkillInvokeService skillInvokeService) {
        this.skillInvokeService = skillInvokeService;
    }

    @Override
    public String name() {
        return "skill_invoke";
    }

    @Override
    public String description() {
        return "启动或继续多轮 Skill 工作流（非单步只读查询）。"
                + "麦当劳：bind=绑定账号、order=点餐、coupons=领券、points=积分兑换、query_order=查/取消订单。"
                + "滴滴：estimate=估价叫车、list_orders=我的订单、cancel=取消订单。"
                + "出行：plan=旅游/出行规划。"
                + "用户已在 Skill 多轮中时必须用 action=continue，并传 user_text=用户原文；"
                + "禁止在进行中会话用空文本重新 estimate/order/plan。"
                + "绑定麦当劳/点餐/叫车/领券等必须调本 Tool，禁止用 mcdonalds_query 代替绑定或下单。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("skill", Map.of(
                "type", "string",
                "enum", List.of("mcdonalds", "didi", "travel"),
                "description", "Skill 名称"));
        properties.put("action", Map.of(
                "type", "string",
                "description", "子动作：mcdonalds=bind|order|coupons|points|query_order|continue；"
                        + "didi=estimate|list_orders|cancel|continue；travel=plan|continue"));
        properties.put("user_text", Map.of(
                "type", "string",
                "description", "用户本轮原文（继续流程时必填）"));
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", List.of("skill", "action"));
    }

    @Override
    public String execute(String input) {
        return "错误：skill_invoke 需要用户上下文";
    }

    @Override
    public String execute(String userId, String input) {
        return execute(userId, input, null);
    }

    @Override
    public String execute(String userId, String input, String userMessage) {
        String skill = ToolJson.field(input, "skill");
        String action = ToolJson.field(input, "action");
        if (skill == null || skill.isBlank() || action == null || action.isBlank()) {
            return "错误：缺少 skill 或 action";
        }
        String normalizedSkill = skill.trim().toLowerCase();
        String normalizedAction = action.trim().toLowerCase();
        if (!isValidAction(normalizedSkill, normalizedAction)) {
            return "错误：不支持的 skill/action 组合：" + normalizedSkill + "/" + normalizedAction;
        }
        String userText = ToolJson.field(input, "user_text");
        if (userText == null || userText.isBlank()) {
            userText = userMessage;
        }
        return skillInvokeService.invoke(userId, userText == null ? "" : userText,
                normalizedSkill, normalizedAction);
    }

    @Override
    public boolean supports(String userId, String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return true;
        }
        String m = userMessage.toLowerCase();
        if (mentionsSkillWorkflow(m)) {
            return true;
        }
        return skillInvokeService.hasActiveSkillSession(userId);
    }

    private static boolean mentionsSkillWorkflow(String message) {
        return message.contains("绑定麦当劳") || message.contains("绑定 mcd")
                || message.contains("点麦当劳") || message.contains("麦当劳点餐")
                || message.contains("领麦当劳") || message.contains("麦麦省")
                || message.contains("叫滴滴") || message.contains("滴滴打车")
                || message.contains("出行规划") || message.contains("旅游规划")
                || message.contains("帮我规划");
    }

    private static boolean isValidAction(String skill, String action) {
        return switch (skill) {
            case "mcdonalds" -> MCD_ACTIONS.contains(action);
            case "didi" -> DIDI_ACTIONS.contains(action);
            case "travel" -> TRAVEL_ACTIONS.contains(action);
            default -> false;
        };
    }
}
