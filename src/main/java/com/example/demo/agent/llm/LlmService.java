package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * LLM 编排层——标准 OpenAI Function Calling 循环。
 *
 * <p>工具定义通过请求体的 {@code tools} 数组传递，LLM 返回 {@code tool_calls} 指示调用。
 * 最多循环 5 轮，防止无限调用。</p>
 */
@Slf4j
@Service
public class LlmService {

    private static final int MAX_LOOPS = 5;

    private final LlmClient llmClient;
    private final PromptBuilder promptBuilder;
    private final ToolCallParser toolCallParser;
    private final ContextMemory contextMemory;
    private final ToolRegistry toolRegistry;

    public LlmService(LlmClient llmClient, PromptBuilder promptBuilder,
                      ToolCallParser toolCallParser, ContextMemory contextMemory,
                      ToolRegistry toolRegistry) {
        this.llmClient = llmClient;
        this.promptBuilder = promptBuilder;
        this.toolCallParser = toolCallParser;
        this.contextMemory = contextMemory;
        this.toolRegistry = toolRegistry;
    }

    /** ChatHandler → 此方法 → 构建 tools 列表 → 循环调 LlmClient.call() → 解析 tool_calls → 执行 Tool → 回复 */
    public ChatResult chat(String userId, String userMessage, byte[] imageBytes) {
        long totalStarted = System.nanoTime();
        log.info("LLM 开始, userId={}, hasImage={}", userId, imageBytes != null);

        try {
            List<PromptBuilder.ToolResult> toolResults = new ArrayList<>();

            for (int round = 0; round < MAX_LOOPS; round++) {
                long roundStarted = System.nanoTime();
                log.info("第 {} 轮", round + 1);

                // 构建 prompt + 工具列表
                String prompt = promptBuilder.buildPrompt(userId, userMessage, toolResults);
                List<Map<String, Object>> tools = toolRegistry.buildOpenAiTools(userId, userMessage);

                // 调用 LLM（带 tools 数组）
                LlmResponse response;
                try {
                    response = (round == 0 && imageBytes != null)
                            ? llmClient.call(prompt, imageBytes, tools)
                            : llmClient.call(prompt, null, tools);
                } finally {
                    log.info("LATENCY stage=llm_round round={} llmRoundMs={}",
                            round + 1, elapsed(roundStarted));
                }

                // 判断是否有 tool_calls
                if (response.hasToolCalls()) {
                    LlmClient.LlmResponse.ToolCall tc = response.toolCalls().get(0);
                    String toolName = tc.name();
                    String args = tc.arguments();

                    // 意图校验
                    if (!toolRegistry.has(toolName)
                            || !toolRegistry.supports(toolName, userId, userMessage)) {
                        log.warn("拒绝不匹配的工具调用: tool={}", toolName);
                        toolResults.add(new PromptBuilder.ToolResult(toolName, args,
                                "调用被拒绝：该工具与当前消息不匹配"));
                        continue;
                    }

                    String result = toolRegistry.execute(toolName, userId, args);
                    toolResults.add(new PromptBuilder.ToolResult(toolName, args, result));
                    log.info("工具 {} 完成，继续循环", toolName);
                } else {
                    log.info("LLM 直接回复");
                    contextMemory.append(userId, userMessage, response.content());
                    return ChatResult.success(response.content());
                }
            }

            // 强制作答
            log.warn("达到最大轮次");
            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
            LlmResponse finalResp = llmClient.call(finalPrompt);
            contextMemory.append(userId, userMessage, finalResp.content());
            return ChatResult.success(finalResp.content());

        } catch (Exception e) {
            log.error("LLM 处理失败: {}", e.getMessage(), e);
            return ChatResult.failure();
        } finally {
            log.info("LATENCY stage=llm_total llmTotalMs={}", elapsed(totalStarted));
        }
    }

    private String buildFinalPrompt(String userMessage, List<PromptBuilder.ToolResult> results) {
        StringBuilder sb = new StringBuilder("用户问题：").append(userMessage).append("\n\n已获取信息：\n");
        for (PromptBuilder.ToolResult tr : results)
            sb.append("- ").append(tr.tool()).append(": ").append(tr.result()).append("\n");
        sb.append("\n请根据以上信息用自然语言回复用户。");
        return sb.toString();
    }

    private long elapsed(long startedNanos) { return (System.nanoTime() - startedNanos) / 1_000_000; }

    public record ChatResult(boolean success, String content) {
        public static ChatResult success(String c) { return new ChatResult(true, c); }
        public static ChatResult failure() { return new ChatResult(false, ""); }
    }
}
