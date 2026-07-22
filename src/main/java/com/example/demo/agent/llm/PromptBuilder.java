package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 提示词构造器——系统角色 + 对话历史 + 用户消息。
 * 工具描述不再通过 prompt 传递，改用 API 请求体的 tools 数组（标准 Function Calling）。
 */
@Component
public class PromptBuilder {

    private final ContextMemory contextMemory;
    private static final int MAX_ROUNDS = 5;

    public PromptBuilder(ContextMemory contextMemory) {
        this.contextMemory = contextMemory;
    }

    /** LlmService → 此方法：拼系统角色 + 历史对话 + 已执行工具结果 + 用户消息 */
    public String buildPrompt(String userId, String userMessage, List<ToolResult> toolResults) {
        String history = contextMemory.buildHistory(userId);

        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政，一个智能助手。\n\n");
        sb.append("规则：\n");
        sb.append("- Tool 元问题（问有哪些工具/有没有某工具等）→ 只调用 tool_list，不要调用被问到的那个工具\n");
        sb.append("- 语音/TTS：不要在回复正文里写舞台说明（如「用xx声朗读」）。语音生成对应 tool 为 voice_reply / voice_repeat\n");
        sb.append("- 换默认音色 → voice_set\n");
        sb.append("- 用户语音输入识别 → speech_recognition\n");
        sb.append("- 查天气 → weather\n\n");

        // 历史对话
        if (!history.isEmpty()) {
            sb.append(history).append("\n");
        }

        // 已执行工具的结果
        if (!toolResults.isEmpty()) {
            sb.append("已调用的工具及结果：\n");
            for (ToolResult tr : toolResults) {
                sb.append("- ").append(tr.tool()).append("(").append(tr.input())
                        .append("): ").append(tr.result()).append("\n");
            }
            sb.append("\n信息是否足够回答？足够就回复，不够继续调工具。\n");
        }

        sb.append("\n用户消息：").append(userMessage);

        if (toolResults.size() >= MAX_ROUNDS - 1) {
            sb.append("\n（已达工具调用上限，请直接回复）");
        }

        return sb.toString();
    }

    public record ToolResult(String tool, String input, String result) {}
}
