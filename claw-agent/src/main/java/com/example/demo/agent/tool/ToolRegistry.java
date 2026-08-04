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
 * {@link Tool#supports(String, String)} 仅用于有状态工具（如 speech_recognition 需暂存语音），
 * 其余工具始终暴露，由 LLM 根据 description 决策。</p>
 */
@Slf4j
@Component
public class ToolRegistry {
    //spring会自动注入已有的tool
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
     * 构建 OpenAI Function Calling 标准格式的 tools 数组。
     *
     * @param userId      用户 ID（供 ASR 等检查暂存媒体）
     * @param userMessage 用户原始消息（用于 {@link Tool#supports} 过滤）
     * @return 匹配工具的 JSON 结构列表
     */
    public List<Map<String, Object>> buildOpenAiTools(String userId, String userMessage) {
        //新建list存给大模型展示的工具
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        //遍历已有的tool
        for (Tool tool : tools.values()) {
            //筛选与用户问题相关的tool给llm，避免一次性把所有tool给llm导致错乱
            if (userMessage == null || tool.supports(userId, userMessage)) {
                //一个tool内部格式为map，类型，功能（工具名字，介绍，参数（参数也是map形式））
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
        //部分工具的执行不需要用户id，给测试，后台任务，全局调用用的，作用是少写一个null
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
    /**
     * 执行指定工具（无用户原文）。
     *
     * @param toolName 工具名
     * @param userId   当前用户 ID（可为 null）
     * @param input    工具参数
     * @return 执行结果
     */
    public String execute(String toolName, String userId, String input) {
        return execute(toolName, userId, input, null);
    }

    /**
     * 执行指定工具。
     *
     * @param toolName    工具名
     * @param userId      当前用户 ID（可为 null）
     * @param input       工具参数
     * @param userMessage 本轮用户原文（可为 null）
     * @return 执行结果，工具不存在则返回错误信息
     */
    public String execute(String toolName, String userId, String input, String userMessage) {
        Tool tool = tools.get(toolName);
        if (tool == null) {
            return "未知工具: " + toolName;
        }
        log.info("调用工具: {} → {}", toolName, input);
        long started = System.nanoTime();
        try {
            if (userId == null) {
                return tool.execute(input);
            }
            return tool.execute(userId, input, userMessage);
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
     * 判断工具是否支持处理该条用户消息。
     *
     * @param toolName    工具名称
     * @param userId      当前用户 ID
     * @param userMessage 用户原始消息文本
     * @return 工具存在且支持该消息时返回 true
     */
    public boolean supports(String toolName, String userId, String userMessage) {
        //通过工具名称获取工具
        Tool tool = tools.get(toolName);
        //判断工具是否存在或工具是否符合用户需求
        return tool != null && tool.supports(userId, userMessage);
    }

}
