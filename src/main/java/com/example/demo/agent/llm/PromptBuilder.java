package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.impl.ToolRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 提示词构造器——根据场景拼装不同的 prompt
 */
@Component
@RequiredArgsConstructor
public class PromptBuilder {

    private final ContextMemory contextMemory;
    private final ToolRegistry toolRegistry;
    private static final int MAX_ROUNDS = 5;

    /** 构建带工具结果的持续对话 prompt */
    public String buildPrompt(String userId, String userMessage, List<ToolResult> toolResults) {
        String history = contextMemory.buildHistory(userId);

        StringBuilder sb = new StringBuilder();
        sb.append("""
                你是一个智能助手。你可以直接回答用户，也可以调用工具获取信息。

                可用工具：
                """);
        sb.append(toolRegistry.buildToolListPrompt());
        sb.append("\n规则：\n");

        if (toolResults.isEmpty()) {
            sb.append("如果需要调用工具，只输出 JSON：{\"tool\":\"工具名\",\"input\":\"查询内容\"}，不要输出其他内容\n");
        }

        // 拼接已执行过的工具结果
        if (!toolResults.isEmpty()) {
            sb.append("你已调用的工具及结果：\n");
            for (ToolResult tr : toolResults) {
                sb.append("- ").append(tr.tool()).append("(\"").append(tr.input()).append("\"): ")
                        .append(tr.result()).append("\n");
            }
            sb.append("\n请判断：");
            sb.append("1. 如果还需要调用其他工具，只输出 JSON\n");
            sb.append("2. 如果信息已足够回答用户，直接回复\n");
        }

        if (!history.isEmpty()) {
            sb.append("\n").append(history).append("\n");
        }

        sb.append("\n用户消息：").append(userMessage);

        // 加上轮次限制提示
        if (toolResults.size() >= MAX_ROUNDS - 1) {
            sb.append("\n（已达工具调用次数上限，请直接回复用户）");
        }

        return sb.toString();
    }

    public record ToolResult(String tool, String input, String result) {}

}
