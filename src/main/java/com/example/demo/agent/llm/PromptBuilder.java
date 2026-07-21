package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.ToolRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 提示词构造器——根据当前场景拼装 LLM prompt。
 *
 * <p>组装内容：系统角色 + 可用工具列表 + 工具调用规则 + 历史对话 + 用户消息。</p>
 */
@Component
@RequiredArgsConstructor
public class PromptBuilder {

    private final ContextMemory contextMemory;
    private final ToolRegistry toolRegistry;
    private static final int MAX_ROUNDS = 5;

    /**
     * 构建带工具调用历史的 prompt。
     *
     * @param userId       用户 ID（用于取历史对话）
     * @param userMessage  当前用户消息
     * @param toolResults  前几轮已执行的工具结果（首轮为空）
     * @return 组装好的 prompt
     */
    public String buildPrompt(String userId, String userMessage, List<ToolResult> toolResults) {
        String history = contextMemory.buildHistory(userId);
        String availableTools = toolRegistry.buildToolListPrompt(userId, userMessage);

        StringBuilder sb = new StringBuilder();
        sb.append("你是柯政。只根据最后一条当前用户消息判断是否调用工具，"
                + "不得因为对话历史出现过某类问题就调用工具。\n\n"
                + "Tool 元问题（问有什么 tool/有没有 xx tool，不是要执行它）→ tool_list\n"
                + "语音/TTS（不要在正文写「用xx声朗读」等舞台说明）：\n"
                + "- 有哪些音色 → voice_list；需回答+发 MP3 → voice_reply(音色)；仅朗读上一轮 → voice_repeat(音色)\n"
                + "- 持久换默认音色 → voice_set(音色)；用户语音输入识别 → speech_recognition\n"
                + "- 查天气 → weather(城市名)；「有没有天气 tool」是元问题，勿调 weather\n\n");
        if (availableTools.isBlank()) {
            sb.append("当前用户消息没有匹配的可用工具，请直接回答，禁止输出工具调用 JSON。\n");
        } else {
            sb.append("当前消息可用工具：\n").append(availableTools);
        }
        sb.append("\n规则：\n");

        if (toolResults.isEmpty() && !availableTools.isBlank()) {
            sb.append("如果需要调用工具，只输出 JSON：{\"tool\":\"工具名\",\"input\":\"查询内容\"}，不要输出其他内容\n");
        }

        if (!toolResults.isEmpty()) {
            sb.append("工具请求处理结果：\n");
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

        if (toolResults.size() >= MAX_ROUNDS - 1) {
            sb.append("\n（已达工具调用次数上限，请直接回复用户）");
        }

        return sb.toString();
    }

    /**
     * 工具执行结果记录。
     *
     * @param tool   工具名称
     * @param input  工具输入参数
     * @param result 工具执行结果
     */
    public record ToolResult(String tool, String input, String result) {}

}
