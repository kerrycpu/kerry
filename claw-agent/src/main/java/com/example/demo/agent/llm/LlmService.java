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
 * LLM 编排层——标准 Function Calling 循环（≤7 轮）。
 *
 * <p>模型往返走 {@link ChatRoundClient}（LangChain4j）；去重、
 * {@code disableAfterFirstSuccess}、{@code blocksOtherToolsOnSuccess} 仍在本类处理。
 * 对相同工具+相同参数的成功调用会去重；若某轮全部为重复，
 * 首轮注入提示后继续循环（避免打断「查数据→写飞书」等多步任务），
 * 连续两轮全重复才强制收尾生成回复。</p>
 */
@Slf4j
@Service
public class LlmService {

    private static final int MAX_LOOPS = 7;

    private final ChatRoundClient chatRoundClient;
    private final PromptBuilder promptBuilder;
    private final MemoryService memoryService;
    private final ToolRegistry toolRegistry;
    private final AgentTraceRecorder traceRecorder;

    /**
     * @param chatRoundClient 一轮 LLM 往返（LangChain4j）
     * @param promptBuilder   提示词
     * @param memoryService   对话记忆
     * @param toolRegistry    工具注册表
     * @param traceRecorder   链路追踪
     */
    public LlmService(ChatRoundClient chatRoundClient, PromptBuilder promptBuilder,
                      MemoryService memoryService, ToolRegistry toolRegistry,
                      AgentTraceRecorder traceRecorder) {
        this.chatRoundClient = chatRoundClient;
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
                List<Map<String, Object>> tools = applyToolFilters(
                        toolRegistry.buildOpenAiTools(userId, userMessage), toolResults);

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
                                || isToolBlockedByPreviousResults(toolName, toolResults)) {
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
                            safeMemoryAppend(userId, userMessage, finalResp.content());
                            safePersistWorkMemory(userId, userMessage, toolResults);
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
                    safeMemoryAppend(userId, userMessage, response.content());
                    safePersistWorkMemory(userId, userMessage, toolResults);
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
            safeMemoryAppend(userId, userMessage, finalResp.content());
            safePersistWorkMemory(userId, userMessage, toolResults);
            traceRecorder.setFinalReply(finalResp.content());
            return ChatResult.success(finalResp.content());

        } catch (Exception e) {
            log.error("LLM 处理失败: {}", e.getMessage(), e);
            traceRecorder.fail(e.getMessage());
            // 清除 Redis 等底层调用遗留的中断标记，避免影响后续 H2 Trace 写入
            Thread.currentThread().interrupted();
            return ChatResult.failure();
        } finally {
            log.info("LATENCY stage=llm_total llmTotalMs={}", elapsed(totalStarted));
        }
    }

    /**
     * 按是否需要文本流式选择 {@link ChatRoundClient#stream} 或 {@link ChatRoundClient#complete}。
     *
     * @param userId          用户 ID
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
        if (onTextDelta == null && onThinkingDelta == null) {
            return chatRoundClient.complete(userId, prompt, tools);
        }

        // 工具轮可能先产生面向用户的前置文本，只有确认该轮没有工具调用后才能下发，
        // 否则工具执行后的最终回复会与前置文本同时显示。
        StringBuilder pendingText = new StringBuilder();
        Consumer<String> bufferedTextDelta = onTextDelta == null
                ? null
                : piece -> {
                    if (piece != null && !piece.isEmpty()) {
                        pendingText.append(piece);
                    }
                };
        LlmResponse response = chatRoundClient.stream(
                userId, prompt, tools, bufferedTextDelta, onThinkingDelta);
        if (!response.hasToolCalls() && onTextDelta != null && !pendingText.isEmpty()) {
            onTextDelta.accept(pendingText.toString());
        }
        return response;
    }

    private void safeMemoryAppend(String userId, String userMessage, String reply) {
        try {
            memoryService.append(userId, userMessage, reply);
        } catch (Exception e) {
            log.warn("写入对话记忆失败（不影响回复）: {}", e.getMessage());
        }
    }

    private void safePersistWorkMemory(
            String userId, String userMessage, List<PromptBuilder.ToolResult> toolResults) {
        try {
            persistWorkMemory(userId, userMessage, toolResults);
        } catch (Exception e) {
            log.warn("保存工作记忆失败（不影响回复）: {}", e.getMessage());
        }
    }

    private void persistWorkMemory(
            String userId, String userMessage, List<PromptBuilder.ToolResult> toolResults) {
        memoryService.recordWorkMemory(userId, userMessage, toolResults);
        if (toolResults.size() >= 5) {
            memoryService.saveWorkflow(userId, memoryService.buildWorkflowFact(userMessage, toolResults));
        }
    }

    /**
     * 按 Tool 自身声明的过滤规则从可用工具列表中移除已被禁用的工具。
     * 规则来源：{@link Tool#disableAfterFirstSuccess()}、{@link Tool#blocksOtherToolsOnSuccess()}。
     */
    private List<Map<String, Object>> applyToolFilters(
            List<Map<String, Object>> tools, List<PromptBuilder.ToolResult> toolResults) {
        java.util.Set<String> blocked = collectBlockedToolNames(toolResults);
        if (blocked.isEmpty()) {
            return tools;
        }
        return tools.stream()
                .filter(t -> !blocked.contains(extractToolName(t)))
                .toList();
    }

    /**
     * 检查工具是否被之前的执行结果屏蔽。
     */
    private boolean isToolBlockedByPreviousResults(String toolName, List<PromptBuilder.ToolResult> toolResults) {
        return collectBlockedToolNames(toolResults).contains(toolName);
    }

    /**
     * 扫描已执行结果，收集应被禁用的工具名。
     */
    private java.util.Set<String> collectBlockedToolNames(List<PromptBuilder.ToolResult> toolResults) {
        java.util.Set<String> blocked = new java.util.HashSet<>();
        for (PromptBuilder.ToolResult tr : toolResults) {
            if (!isSuccessfulToolResult(tr.result())) {
                continue;
            }
            com.example.demo.agent.tool.Tool tool = toolRegistry.get(tr.tool());
            if (tool == null) {
                continue;
            }
            if (tool.disableAfterFirstSuccess()) {
                blocked.add(tool.name());
            }
            blocked.addAll(tool.blocksOtherToolsOnSuccess());
        }
        return blocked;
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
