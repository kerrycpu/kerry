package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.impl.ToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * LLM 编排层——循环调用模式：LLM 可多次请求工具，直到能直接回复为止
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmService {

    private static final int MAX_LOOPS = 5;

    private final LlmClient llmClient;
    private final PromptBuilder promptBuilder;
    private final ToolCallParser toolCallParser;
    private final ContextMemory contextMemory;
    private final ToolRegistry toolRegistry;

    public String chat(String userId, String userMessage, byte[] imageBytes) {
        log.info("LLM 开始处理, userId: {}, 有图片: {}", userId, imageBytes != null);

        try {
            List<PromptBuilder.ToolResult> toolResults = new ArrayList<>();

          for (int round = 0; round < MAX_LOOPS; round++) {
                log.info("第 {} 轮", round + 1);

                String prompt = promptBuilder.buildPrompt(userId, userMessage, toolResults);
                // 只有第一轮带图片，后续 LLM 已经在上下文里知道图片内容
                String response = (round == 0 && imageBytes != null)
                        ? llmClient.call(prompt, imageBytes)
                        : llmClient.call(prompt);

                ToolCallParser.ToolCall toolCall = toolCallParser.parse(response);

                if (toolCall != null && toolRegistry.has(toolCall.tool())) {
                    String result = toolRegistry.execute(toolCall.tool(), toolCall.input());
                    toolResults.add(new PromptBuilder.ToolResult(
                            toolCall.tool(), toolCall.input(), result));
                    log.info("工具 {} 执行完成，继续循环", toolCall.tool());
                } else {
                    log.info("LLM 直接回复，结束");
                    contextMemory.append(userId, userMessage, response);
                    return response;
                }
            }

            log.warn("达到最大轮次，强制组织最终回复");
            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
            String finalReply = llmClient.call(finalPrompt);
            contextMemory.append(userId, userMessage, finalReply);
            return finalReply;

        } catch (Exception e) {
            log.error("LLM 处理失败: {}", e.getMessage(), e);
            return "AI 暂时无法回复，请稍后再试";
        }
    }

    private String buildFinalPrompt(String userMessage, List<PromptBuilder.ToolResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户问题：").append(userMessage).append("\n\n");
        sb.append("已获取的信息：\n");
        for (PromptBuilder.ToolResult tr : results) {
            sb.append("- ").append(tr.tool()).append(": ").append(tr.result()).append("\n");
        }
        sb.append("\n请根据以上信息，用自然语言回复用户。");
        return sb.toString();
    }

}
