package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具注册中心——管理所有 Tool，提供查找和执行
 */
@Slf4j
@Component
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry(List<Tool> toolList) {
        for (Tool tool : toolList) {
            tools.put(tool.name(), tool);
            log.info("注册工具: {}", tool.name());
        }
    }

    /** 给 LLM 看的工具清单 */
    public String buildToolListPrompt() {
        StringBuilder sb = new StringBuilder();
        for (Tool tool : tools.values()) {
            sb.append("- ").append(tool.name()).append(": ").append(tool.description()).append("\n");
        }
        return sb.toString();
    }

    /** 执行指定工具 */
    public String execute(String toolName, String input) {
        Tool tool = tools.get(toolName);
        if (tool == null) {
            return "未知工具: " + toolName;
        }
        log.info("调用工具: {} → {}", toolName, input);
        return tool.execute(input);
    }

    public boolean has(String toolName) {
        return tools.containsKey(toolName);
    }

}
