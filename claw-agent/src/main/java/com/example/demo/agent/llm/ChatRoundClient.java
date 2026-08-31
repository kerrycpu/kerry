package com.example.demo.agent.llm;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 一轮 LLM 往返：把 prompt + tools 打成 {@link LlmClient.LlmResponse}，供 {@link LlmService} 循环使用。
 */
public interface ChatRoundClient {

    /**
     * 非流式调用。
     *
     * @param userId 用户 ID；可为 null
     * @param prompt PromptBuilder 拼好的完整文本
     * @param tools  本轮 OpenAI tools（已过滤）；null 或空表示不带工具
     * @return 文本或 tool_calls
     */
    LlmClient.LlmResponse complete(String userId, String prompt, List<Map<String, Object>> tools);

    /**
     * 流式调用；工具轮的正文缓冲由 {@link LlmService} 负责。
     *
     * @param userId          用户 ID；可为 null
     * @param prompt          完整 prompt
     * @param tools           本轮 OpenAI tools；可为 null
     * @param onTextDelta     正文增量；可为 null
     * @param onThinkingDelta 思考增量；可为 null
     * @return 聚合后的完整响应
     */
    LlmClient.LlmResponse stream(
            String userId,
            String prompt,
            List<Map<String, Object>> tools,
            Consumer<String> onTextDelta,
            Consumer<String> onThinkingDelta);
}
