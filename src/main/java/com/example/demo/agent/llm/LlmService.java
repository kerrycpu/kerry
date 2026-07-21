package com.example.demo.agent.llm;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.ToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * LLM 编排层——循环 Function Calling。
 *
 * <h3>处理流程</h3>
 * <ol>
 *   <li>{@link PromptBuilder} 拼装提示词（工具列表 + 历史 + 用户消息）</li>
 *   <li>{@link LlmClient} 发送 HTTP 请求</li>
 *   <li>{@link ToolCallParser} 解析 LLM 是否要调工具
 *     <ul>
 *       <li>是 → 执行工具 → 结果追加到上下文 → 回到第 1 步</li>
 *       <li>否 → 直接返回回复文字</li>
 *     </ul>
 *   </li>
 * </ol>
 *
 * <p>最多循环 {@value #MAX_LOOPS} 轮，防止无限调用。
 * 只有第一轮带图片，后续轮次只传文字（LLM 已看过图）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmService {

    /** 同一消息最多调用 LLM 的轮数上限 */
    private static final int MAX_LOOPS = 5;

    private final LlmClient llmClient;
    private final PromptBuilder promptBuilder;
    private final ToolCallParser toolCallParser;
    private final ContextMemory contextMemory;
    private final ToolRegistry toolRegistry;

    /**
     * 处理消息，支持可选的图片多模态。
     *
     * @param userId      发送方
     * @param userMessage 文本消息
     * @param imageBytes  图片数据（无图片传 {@code null}）
     * @return 成功时 {@code ChatResult.success}，失败时 {@code ChatResult.failure}
     */
    public ChatResult chat(String userId, String userMessage, byte[] imageBytes) {
        long totalStarted = System.nanoTime();
        log.info("LLM 开始处理, userId: {}, 有图片: {}", userId, imageBytes != null);

        try {
            List<PromptBuilder.ToolResult> toolResults = new ArrayList<>();

            for (int round = 0; round < MAX_LOOPS; round++) {
                long roundStarted = System.nanoTime();
                log.info("第 {} 轮", round + 1);

                String prompt = promptBuilder.buildPrompt(userId, userMessage, toolResults);
                // 只有第一轮带图片，后续 LLM 已在上下文中知道图片内容
                String response;
                try {
                    response = (round == 0 && imageBytes != null)
                            ? llmClient.call(prompt, imageBytes)
                            : llmClient.call(prompt);
                } finally {
                    log.info("LATENCY stage=llm_round round={} llmRoundMs={}",
                            round + 1, elapsedMillis(roundStarted));
                }

                ToolCallParser.ToolCall toolCall = toolCallParser.parse(response);

                if (toolCall != null) {
                    // 意图校验：工具是否与当前消息匹配
                    if (!toolRegistry.has(toolCall.tool())
                            || !toolRegistry.supports(toolCall.tool(), userId, userMessage)) {
                        log.warn("拒绝不匹配的工具调用: tool={}, message={}",
                                toolCall.tool(), userMessage);
                        toolResults.add(new PromptBuilder.ToolResult(
                                toolCall.tool(), toolCall.input(),
                                "调用被拒绝：该工具与当前用户消息不匹配，请直接回答原问题"));
                        continue;
                    }

                    String result = toolRegistry.execute(toolCall.tool(), userId, toolCall.input());
                    // 工具结果可直接回复（如天气）则跳过下一轮 LLM 润色
                    if (toolRegistry.isDirectReply(toolCall.tool())) {
                        log.info("工具 {} 的结果可直接回复，跳过下一轮 LLM", toolCall.tool());
                        contextMemory.append(userId, userMessage, result);
                        return ChatResult.success(result);
                    }
                    toolResults.add(new PromptBuilder.ToolResult(
                            toolCall.tool(), toolCall.input(), result));
                    log.info("工具 {} 执行完成，继续循环", toolCall.tool());
                } else {
                    log.info("LLM 直接回复，结束");
                    contextMemory.append(userId, userMessage, response);
                    return ChatResult.success(response);
                }
            }

            // 轮次用尽，强制总结
            log.warn("达到最大轮次，强制组织最终回复");
            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
            String finalReply = llmClient.call(finalPrompt);
            contextMemory.append(userId, userMessage, finalReply);
            return ChatResult.success(finalReply);

        } catch (Exception e) {
            log.error("LLM 处理失败: {}", e.getMessage(), e);
            return ChatResult.failure();
        } finally {
            log.info("LATENCY stage=llm_total llmTotalMs={}", elapsedMillis(totalStarted));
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

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    /**
     * LLM 调用结果。
     *
     * @param success 是否成功
     * @param content 回复正文；失败时为空字符串
     */
    public record ChatResult(boolean success, String content) {
        /**
         * 创建成功结果。
         *
         * @param content 回复正文
         * @return 成功的 ChatResult
         */
        public static ChatResult success(String content) {
            return new ChatResult(true, content);
        }

        /**
         * 创建失败结果。
         *
         * @return 失败的 ChatResult
         */
        public static ChatResult failure() {
            return new ChatResult(false, "");
        }
    }

}
