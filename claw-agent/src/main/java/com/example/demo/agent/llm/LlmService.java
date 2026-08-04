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
import java.util.function.Consumer;

/**
 * LLM 编排层——标准 OpenAI Function Calling 循环。
 *
 * <p>对相同工具+相同参数的成功调用会去重；若某轮全部为重复，
 * 首轮注入提示后继续循环（避免打断「查数据→写飞书」等多步任务），
 * 连续两轮全重复才强制收尾生成回复。</p>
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
        return chat(userId, userMessage, userMessage, null, null);
    }

    /**
     * 非流式聊天（微信等通道）。
     *
     * @param userId        用户 ID
     * @param userMessage   用户原文（写入记忆）
     * @param promptContent 实际送入模型的内容
     * @return 聊天结果
     */
    public ChatResult chat(String userId, String userMessage, String promptContent) {
        return chat(userId, userMessage, promptContent, null, null);
    }

    /**
     * 聊天编排；正文流式回调。
     *
     * @param userId        用户 ID
     * @param userMessage   用户原文（写入记忆）
     * @param promptContent 实际送入模型的内容
     * @param onTextDelta   文本增量回调；null 则整包返回
     * @return 聊天结果
     */
    public ChatResult chat(
            String userId,
            String userMessage,
            String promptContent,
            Consumer<String> onTextDelta) {
        return chat(userId, userMessage, promptContent, onTextDelta, null);
    }

    /**
     * 聊天编排；正文 + 思考过程流式回调（桌面端）。
     *
     * @param userId          用户 ID
     * @param userMessage     用户原文（写入记忆）
     * @param promptContent   实际送入模型的内容
     * @param onTextDelta     文本增量回调；null 则整包返回
     * @param onThinkingDelta 思考增量回调；可为 null
     * @return 聊天结果
     */
    public ChatResult chat(
            String userId,
            String userMessage,
            String promptContent,
            Consumer<String> onTextDelta,
            Consumer<String> onThinkingDelta) {
        long totalStarted = System.nanoTime();
        log.info("LLM 开始, userId={} stream={}", userId, onTextDelta != null);
        traceRecorder.mark("llm");

        try {
            List<PromptBuilder.ToolResult> toolResults = new ArrayList<>();

            boolean forceBreak = false;
            int consecutiveAllDuplicateRounds = 0;

            for (int round = 0; round < MAX_LOOPS; round++) {
                long roundStarted = System.nanoTime();
                log.info("第 {} 轮", round + 1);
                traceRecorder.mark("llm");

                String prompt = promptBuilder.buildPrompt(userId, userMessage, promptContent, toolResults);
                List<Map<String, Object>> tools = filterToolsAfterDrawio(
                        filterToolsAfterKaiqiu(
                                toolRegistry.buildOpenAiTools(userId, userMessage), toolResults),
                        toolResults);

                LlmResponse response;
                try {
                    response = invokeModel(userId, prompt, tools, onTextDelta, onThinkingDelta);
                } finally {
                    log.info("LATENCY stage=llm_round round={} llmRoundMs={}",
                            round + 1, elapsed(roundStarted));
                }
                recordTokenUsage(response);

                if (response.hasToolCalls()) {
                    boolean anyExecuted = false;
                    for (LlmClient.LlmResponse.ToolCall tc : response.toolCalls()) {
                        String toolName = tc.name();
                        String args = tc.arguments();

                        if (!toolRegistry.has(toolName)
                                || !toolRegistry.supports(toolName, userId, userMessage)
                                || isBlockedAfterKaiqiu(toolName, toolResults)
                                || isBlockedAfterDrawio(toolName, toolResults)) {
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

                        String result = toolRegistry.execute(toolName, userId, args, userMessage);
                        traceRecorder.tool(toolName, args, result);
                        toolResults.add(new PromptBuilder.ToolResult(toolName, args, result));
                        log.info("工具 {} 完成", toolName);
                        anyExecuted = true;
                    }
                    if (!anyExecuted) {
                        if (allDuplicateToolCalls(response, toolResults)) {
                            consecutiveAllDuplicateRounds++;
                            // 首轮全重复：继续循环，给模型改用其他工具完成任务的机会
                            // （例如已 news+read_doc，却重复 news，应改调 feishu_docs append_content）
                            if (consecutiveAllDuplicateRounds < 2) {
                                log.info("本轮均为重复工具调用，注入提示后继续循环 ({}/2)",
                                        consecutiveAllDuplicateRounds);
                                continue;
                            }
                            log.info("连续均为重复工具调用，直接生成回复");
                            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
                            LlmResponse finalResp = invokeModel(userId, finalPrompt, null, onTextDelta, onThinkingDelta);
                            recordTokenUsage(finalResp);
                            traceRecorder.text("llm_reply", finalResp.content());
                            memoryService.append(userId, userMessage, finalResp.content());
                            persistWorkMemory(userId, userMessage, toolResults);
                            traceRecorder.setFinalReply(finalResp.content());
                            return ChatResult.success(finalResp.content());
                        }
                        log.warn("本轮所有工具调用被拦截，强制结束循环");
                        forceBreak = true;
                        break;
                    }
                    consecutiveAllDuplicateRounds = 0;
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

            if (forceBreak) {
                log.warn("工具重复调用被强制退出");
                traceRecorder.mark("llm_force_break");
            } else {
                log.warn("达到最大轮次");
                traceRecorder.mark("llm_max");
            }
            String finalPrompt = buildFinalPrompt(userMessage, toolResults);
            LlmResponse finalResp = invokeModel(userId, finalPrompt, null, onTextDelta, onThinkingDelta);
            recordTokenUsage(finalResp);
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

    /**
     * 按是否需要文本流式选择 {@link LlmClient#streamCall} 或 {@link LlmClient#call}。
     *
     * @param prompt          完整 prompt
     * @param tools           工具列表；可为 null
     * @param onTextDelta     文本增量；null 则非流式
     * @param onThinkingDelta 思考增量
     * @return 模型响应
     */
    private LlmResponse invokeModel(
            String userId,
            String prompt,
            List<Map<String, Object>> tools,
            Consumer<String> onTextDelta,
            Consumer<String> onThinkingDelta) {
        if (onTextDelta != null || onThinkingDelta != null) {
            return llmClient.streamCall(userId, prompt, null, tools, onTextDelta, onThinkingDelta);
        }
        return llmClient.call(userId, prompt, null, tools);
    }

    private void persistWorkMemory(
            String userId, String userMessage, List<PromptBuilder.ToolResult> toolResults) {
        memoryService.recordWorkMemory(userId, userMessage, toolResults);
        if (toolResults.size() >= 5) {
            memoryService.saveWorkflow(userId, memoryService.buildWorkflowFact(userMessage, toolResults));
        }
    }

    private List<Map<String, Object>> filterToolsAfterDrawio(
            List<Map<String, Object>> tools, List<PromptBuilder.ToolResult> toolResults) {
        if (!hasDrawioCreateAttempt(toolResults)) {
            return tools;
        }
        return tools.stream()
                .filter(tool -> !"drawio".equals(extractToolName(tool)))
                .toList();
    }

    private static boolean isBlockedAfterDrawio(String toolName, List<PromptBuilder.ToolResult> toolResults) {
        return "drawio".equals(toolName) && hasDrawioCreateAttempt(toolResults);
    }

    /** 同一轮对话内 drawio create 只允许执行一次（避免 LLM 因描述微变反复重试）。 */
    private static boolean hasDrawioCreateAttempt(List<PromptBuilder.ToolResult> toolResults) {
        return toolResults.stream().anyMatch(tr ->
                "drawio".equals(tr.tool())
                        && isDrawioCreate(tr.input())
                        && tr.result() != null
                        && !tr.result().startsWith("调用被拒绝"));
    }

    private static boolean isDrawioCreate(String args) {
        return args != null && args.replaceAll("\\s+", "").contains("\"action\":\"create\"");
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

    private void recordTokenUsage(LlmResponse response) {
        if (response == null) {
            log.info("TOKEN recordTokenUsage: response=null");
            return;
        }
        if (response.usage() == null) {
            log.info("TOKEN recordTokenUsage: usage=null contentLen={}",
                    response.content() != null ? response.content().length() : 0);
            return;
        }
        log.info("TOKEN recordTokenUsage: prompt={} completion={} total={}",
                response.usage().promptTokens(),
                response.usage().completionTokens(),
                response.usage().totalTokens());
        traceRecorder.addTokenUsage(
                response.usage().promptTokens(),
                response.usage().completionTokens());
    }

    private static boolean isDuplicateToolCall(
            List<PromptBuilder.ToolResult> toolResults, String toolName, String args) {
        if ("drawio".equals(toolName) && isDrawioCreate(args)) {
            return hasDrawioCreateAttempt(toolResults);
        }
        String normalized = normalizeToolArgs(args);
        return toolResults.stream().anyMatch(tr ->
                toolName.equals(tr.tool())
                        && normalized.equals(normalizeToolArgs(tr.input()))
                        && isSuccessfulToolResult(tr.result()));
    }

    private static boolean allDuplicateToolCalls(
            LlmResponse response, List<PromptBuilder.ToolResult> toolResults) {
        if (!response.hasToolCalls()) {
            return false;
        }
        return response.toolCalls().stream()
                .allMatch(tc -> isDuplicateToolCall(toolResults, tc.name(), tc.arguments()));
    }

    /** 仅当上一轮同参调用已成功时才视为重复，失败或提示类结果允许重试。 */
    private static boolean isSuccessfulToolResult(String result) {
        if (result == null || result.isBlank()) {
            return false;
        }
        if (result.startsWith("错误")) {
            return false;
        }
        if (result.contains("请勿重复调用") || result.contains("调用被拒绝")) {
            return false;
        }
        return true;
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
                previous + "\n【请勿重复调用该工具与相同参数。"
                        + "若用户任务尚未完成，请改用其他工具或参数继续；"
                        + "例如写入/追加飞书文档请调用 feishu_docs action=append_content（需 doc_id 与 content）。"
                        + "仅当任务已完成时再直接回复用户。】"));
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
