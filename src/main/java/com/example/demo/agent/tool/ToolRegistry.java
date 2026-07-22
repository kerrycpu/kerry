package com.example.demo.agent.tool;

import com.example.demo.agent.tool.Tool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具注册中心——管理所有 Tool 实现，提供查找、执行、意图匹配。
 *
 * <p>所有 {@link Tool} 的 Spring Bean 在构造时自动收集。
 * 通过 {@link Tool#supports(String)} 实现意图过滤，避免无关工具干扰 LLM 决策。</p>
 */
@Slf4j
@Component
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    /**
     * 构造时自动收集所有 Tool Bean。
     *
     * @param toolList Spring 注入的所有 Tool 实现
     */
    public ToolRegistry(List<Tool> toolList) {
        for (Tool tool : toolList) {
            tools.put(tool.name(), tool);
            log.info("注册工具: {}", tool.name());
        }
    }

    /**
     * 返回全部工具的格式化清单（供 LLM prompt 用）。
     *
     * @return 工具名称与描述的列表文本
     */
    public String buildToolListPrompt() {
        return buildToolListPrompt(null);
    }

    /**
     * 只返回与当前消息匹配的工具清单，过滤无关工具。
     *
     * @param userMessage 用户消息（{@code null} 返回全部）
     * @return 匹配工具的格式化列表文本
     */
    public String buildToolListPrompt(String userMessage) {
        return buildToolListPrompt(null, userMessage);
    }

    /**
     * 只返回与当前消息匹配的工具清单，过滤无关工具。
     *
     * @param userId      用户 ID（供 ASR/识图等检查暂存媒体）
     * @param userMessage 用户消息（{@code null} 返回全部）
     * @return 匹配工具的格式化列表文本
     */
    public String buildToolListPrompt(String userId, String userMessage) {
        StringBuilder sb = new StringBuilder();
        for (Tool tool : tools.values()) {
            if (userMessage == null || tool.supports(userId, userMessage)) {
                sb.append("- ").append(tool.name()).append(": ")
                        .append(tool.description()).append("\n");
            }
        }
        return sb.toString();
    }

    /** 构建 OpenAI Function Calling 标准格式的 tools 数组 */
    public List<Map<String, Object>> buildOpenAiTools(String userId, String userMessage) {
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (Tool tool : tools.values()) {
            if (userMessage == null || tool.supports(userId, userMessage)) {
                Map<String, Object> fn = new LinkedHashMap<>();
                fn.put("name", tool.name());
                fn.put("description", tool.description());
                Map<String, Object> params = tool.parameters();
                if (params != null) fn.put("parameters", params);
                list.add(Map.of("type", "function", "function", fn));
            }
        }
        return list;
    }

    /**
     * 执行指定工具。
     *
     * @param toolName 工具名
     * @param input    工具参数
     * @return 执行结果，工具不存在则返回错误信息
     */
    public String execute(String toolName, String input) {
        return execute(toolName, null, input);
    }

    /**
     * 执行指定工具。
     *
     * @param toolName 工具名
     * @param userId   当前用户 ID（可为 null）
     * @param input    工具参数
     * @return 执行结果，工具不存在则返回错误信息
     */
    /** LlmService → 此方法 → 从 Map 取 Tool → tool.execute(userId, input) → 返回字符串结果 */
    public String execute(String toolName, String userId, String input) {
        Tool tool = tools.get(toolName);
        if (tool == null) {
            return "未知工具: " + toolName;
        }
        log.info("调用工具: {} → {}", toolName, input);
        long started = System.nanoTime();
        try {
            return userId == null ? tool.execute(input) : tool.execute(userId, input);
        } finally {
            log.info("LATENCY stage=tool tool={} toolMs={}",
                    toolName, (System.nanoTime() - started) / 1_000_000);
        }
    }

    /**
     * 判断指定工具是否已注册。
     *
     * @param toolName 工具名称
     * @return 已注册时返回 true
     */
    public boolean has(String toolName) {
        return tools.containsKey(toolName);
    }

    /**
     * 判断工具结果是否适合直接回复用户。
     *
     * @param toolName 工具名称
     * @return 工具存在且 {@link Tool#directReply()} 为 true 时返回 true
     */
    /**
     * 判断工具是否支持处理该条用户消息。
     *
     * @param toolName    工具名称
     * @param userId      当前用户 ID
     * @param userMessage 用户消息文本
     * @return 工具存在且支持该消息时返回 true
     */
    public boolean supports(String toolName, String userId, String userMessage) {
        Tool tool = tools.get(toolName);
        return tool != null && tool.supports(userId, userMessage);
    }

}
