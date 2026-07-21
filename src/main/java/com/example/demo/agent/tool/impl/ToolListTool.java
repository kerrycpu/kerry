package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 列出系统全部可用 Tool（回答「有什么 tool」「有没有天气 tool」等元问题）。
 */
@Component
@RequiredArgsConstructor
public class ToolListTool implements Tool {

    private final List<Tool> allTools;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code tool_list}
     */
    @Override
    public String name() {
        return "tool_list";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "列出系统全部可用 Tool 及说明。"
                + "用户询问有哪些工具/有什么 tool/能不能用某功能/有没有某 tool 时调用；input 留空。"
                + "这是元信息查询，不是执行具体功能。";
    }

    /**
     * 返回全部已注册 Tool 的名称与描述。
     *
     * @param input LLM 传入参数（忽略）
     * @return 格式化的 Tool 列表
     */
    @Override
    public String execute(String input) {
        StringBuilder sb = new StringBuilder("系统可用 Tool：\n");
        for (Tool tool : allTools) {
            if ("tool_list".equals(tool.name())) continue;
            sb.append("- ").append(tool.name()).append(": ")
                    .append(tool.description()).append("\n");
        }
        return sb.toString().trim();
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具结果可直接回复用户
     */
    @Override
    public boolean directReply() {
        return true;
    }

    /**
     * 判断用户消息是否在询问 Tool 元信息。
     *
     * @param userMessage 用户消息文本
     * @return 为 Tool 元问题时返回 true
     */
    @Override
    public boolean supports(String userMessage) {
        return ToolMetaSupport.isMetaToolInquiry(userMessage);
    }
}
