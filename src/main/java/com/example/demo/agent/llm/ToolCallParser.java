package com.example.demo.agent.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 工具调用解析器——从 LlmResponse 的 tool_calls 中提取工具名和参数。
 */
@Slf4j
@Component
public class ToolCallParser {

    /**
     * 从 LLM 返回的 tool_calls 中解析第一条工具调用。
     */
    /** LlmService → 此方法 → 从 LlmResponse.toolCalls 取第一条，返回 ToolCall(name, arguments) */
    public ToolCall parse(LlmClient.LlmResponse response) {
        if (response == null || !response.hasToolCalls()) return null;
        LlmClient.LlmResponse.ToolCall tc = response.toolCalls().get(0);
        return new ToolCall(tc.name(), tc.arguments());
    }

    public record ToolCall(String tool, String input) {}
}
