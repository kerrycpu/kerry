package com.example.demo.agent.llm;

import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.example.demo.agent.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * LLM 编排层——标准 OpenAI Function Calling 循环。
 */
@Slf4j
@Service
public class LlmService {

    private static final int MAX_LOOPS = 7;

    private final LlmClient llmClient;
    private final PromptBuilder promptBuilder;
    private final MemoryService memoryService;
    private final ToolRegistry toolRegistry;
    private final AgentTraceRecorder traceRecorder;

    public LlmService(LlmClient llmClient, PromptBuilder promptBuilder,
                      MemoryService memoryService, ToolRegistry toolRegistry,
                      AgentTraceRecorder traceRecorder) {
        this.llmClient = llmClient;
        this.promptBuilder = promptBuilder;
        this.memoryService = memoryService;
        this.toolRegistry = toolRegistry;
        this.traceRecorder = traceRecorder;
    }

    public ChatResult chat(String userId, String userMessage) {
        return chat(userId, userMessage, userMessage);
    }

    public ChatResult chat(String userId, String userMessage, String promptContent) {
        long totalStarted = System.nanoTime();
        log.info("LLM 开始, userId={}", userId);
        traceRecorder.mark("llm");

        try {
            List<PromptBuilder.ToolResult> toolResults = new ArrayList<>();

            for (int round = 0; round < MAX_LOOPS; round++) {
                long roundStarted = System.nanoTime();
                log.info("第 {} 轮", round + 1);
                traceRecorder.mark("llm");

                String prompt = promptBuilder.buildPrompt(userId, userMessage, promptContent, toolResults);
                List<Map<String, Object>> tools = filterToolsAfterKaiqiu(
                        toolRegistry.buildOpenAiTools(userId, userMessage), toolResults);

                LlmResponse response;
                try {
                    response = llmClient.call(prompt, null, tools);
                } finally {
                    log.info("LATENCY stage=llm_round round={} llmRoundMs={}",
                            round + 1, elapsed(roundStarted));
                }

                if (response.hasToolCalls()) {
                    for (LlmClient.LlmResponse.ToolCall tc : response.toolCalls()) {
                        String toolName = tc.name();
                        String args = tc.arguments();

                        if (!toolRegistry.has(toolName)
                                || !toolRegistry.supports(toolName, userId, userMessage)
                                || isBlockedAfterKaiqiu(toolName, toolResults)) {
                            log.warn("拒绝不匹配的工具调用: tool={}", toolName);
                            traceRecorder.text("tool", toolName + " ✗");
                            toolResults.add(new PromptBuilder.ToolResult(toolName, args,
                                    "调用被拒绝：该工具与当前消息不匹配"));
                            continue;
                        }

                        if (isDuplicateToolCall(toolResults, toolName, args)) {
                            log.warn("跳过重复工具调用: tool={} args={}", toolName, args);
                            traceRecorder.text("tool", toolName + "(重复)");
                            appendDuplicateHint(toolResults, toolName, args);
                            continue;
                        }

                        String result = toolRegistry.execute(toolName, userId, args);
                        traceRecorder.tool(toolName, args, result);
                        toolResults.add(new PromptBuilder.ToolResult(toolName, args, result));
                        log.info("工具 {} 完成", toolName);
                    }
                    log.info("本轮 {} 个工具执行完成，继续循环", response.toolCalls().size());
                } else {
                    log.info("LLM 直接回复");
                    traceRecorder.text("llm_reply", response.content());
                    memoryService.append(userId, userMessage, response.content());
                    persistWorkMemory(userId, userMessage, toolResults);
                    traceRecorder.setFinalReply(response.content());
                    return ChatResult.success(response.content());
                }
            }

            log.warn("达到最大轮次");
            traceRecorder.mark("llm_max");
            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
            LlmResponse finalResp = llmClient.call(finalPrompt);
            traceRecorder.text("llm_reply", finalResp.content());
            memoryService.append(userId, userMessage, finalResp.content());
            persistWorkMemory(userId, userMessage, toolResults);
            traceRecorder.setFinalReply(finalResp.content());
            return ChatResult.success(finalResp.content());

        } catch (Exception e) {
            log.error("LLM 处理失败: {}", e.getMessage(), e);
            traceRecorder.fail(e.getMessage());
            return ChatResult.failure();
        } finally {
            log.info("LATENCY stage=llm_total llmTotalMs={}", elapsed(totalStarted));
        }
    }

    private void persistWorkMemory(
            String userId, String userMessage, List<PromptBuilder.ToolResult> toolResults) {
        memoryService.recordWorkMemory(userId, userMessage, toolResults);
        if (toolResults.size() >= 5) {
            memoryService.saveWorkflow(userId, memoryService.buildWorkflowFact(userMessage, toolResults));
        }
    }

    private List<Map<String, Object>> filterToolsAfterKaiqiu(
            List<Map<String, Object>> tools, List<PromptBuilder.ToolResult> toolResults) {
        if (!hasSuccessfulKaiqiuResult(toolResults)) {
            return tools;
        }
        return tools.stream()
                .filter(tool -> !"web_search".equals(extractToolName(tool)))
                .toList();
    }

    private static boolean isBlockedAfterKaiqiu(String toolName, List<PromptBuilder.ToolResult> toolResults) {
        return "web_search".equals(toolName) && hasSuccessfulKaiqiuResult(toolResults);
    }

    private static boolean hasSuccessfulKaiqiuResult(List<PromptBuilder.ToolResult> toolResults) {
        return toolResults.stream().anyMatch(tr ->
                "kaiqiu".equals(tr.tool())
                        && tr.result() != null
                        && !tr.result().startsWith("错误")
                        && !tr.result().startsWith("调用被拒绝"));
    }

    @SuppressWarnings("unchecked")
    private static String extractToolName(Map<String, Object> tool) {
        Object fn = tool.get("function");
        if (fn instanceof Map<?, ?> map) {
            Object name = map.get("name");
            return name == null ? "" : name.toString();
        }
        return "";
    }

    private String buildFinalPrompt(String userMessage, List<PromptBuilder.ToolResult> results) {
        StringBuilder sb = new StringBuilder("用户问题：").append(userMessage).append("\n\n已获取信息：\n");
        for (PromptBuilder.ToolResult tr : results) {
            sb.append("- ").append(tr.tool()).append(": ").append(tr.result()).append("\n");
        }
        sb.append("\n请根据以上信息用自然语言回复用户。");
        return sb.toString();
    }

    private long elapsed(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private static boolean isDuplicateToolCall(
            List<PromptBuilder.ToolResult> toolResults, String toolName, String args) {
        String normalized = normalizeToolArgs(args);
        return toolResults.stream().anyMatch(tr ->
                toolName.equals(tr.tool()) && normalized.equals(normalizeToolArgs(tr.input())));
    }

    private static void appendDuplicateHint(
            List<PromptBuilder.ToolResult> toolResults, String toolName, String args) {
        String normalized = normalizeToolArgs(args);
        boolean alreadyHinted = toolResults.stream().anyMatch(tr ->
                toolName.equals(tr.tool())
                        && normalized.equals(normalizeToolArgs(tr.input()))
                        && tr.result().contains("请勿重复调用"));
        if (alreadyHinted) {
            return;
        }
        String previous = toolResults.stream()
                .filter(tr -> toolName.equals(tr.tool())
                        && normalized.equals(normalizeToolArgs(tr.input())))
                .map(PromptBuilder.ToolResult::result)
                .findFirst()
                .orElse("");
        toolResults.add(new PromptBuilder.ToolResult(toolName, args,
                previous + "\n【请勿重复调用，请根据上述结果直接回复】"));
    }

    private static String normalizeToolArgs(String args) {
        if (args == null) {
            return "";
        }
        return args.replaceAll("\\s+", "");
    }

    public record ChatResult(boolean success, String content) {
        public static ChatResult success(String content) {
            return new ChatResult(true, content);
        }

        public static ChatResult failure() {
            return new ChatResult(false, "");
        }
    }
}
