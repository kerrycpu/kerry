package com.example.demo.agent.llm;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 工具调用解析器——从 LLM 回复文本中提取 JSON 格式的工具调用。
 *
 * <p>LLM 返回纯文本 → 非工具调用，返回 null。
 * LLM 返回 {@code {"tool":"weather","input":"北京"}} → 解析为 ToolCall。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ToolCallParser {

    private final ObjectMapper objectMapper;

    /**
     * 解析工具调用。
     *
     * @param text LLM 返回的完整文本
     * @return 成功解析返回 ToolCall，否则返回 null
     */
    public ToolCall parse(String text) {
        if (text == null) return null;

        String json = stripCodeFence(text.trim());
        if (!json.startsWith("{")) return null;

        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode toolNode = root.path("tool");
            if (!toolNode.isTextual() || toolNode.asText().isBlank()) {
                return null;
            }

            String tool = toolNode.asText();
            String input = root.path("input").asText("");
            log.info("解析到工具调用: {} → {}", tool, input);
            return new ToolCall(tool, input);
        } catch (Exception e) {
            log.warn("解析工具调用失败: {}", e.getMessage());
            return null;
        }
    }

    /** 去掉 Markdown 代码块包裹（```json ... ```） */
    private String stripCodeFence(String text) {
        if (!text.startsWith("```")) return text;
        int contentStart = text.indexOf('\n');
        int contentEnd = text.lastIndexOf("```");
        if (contentStart == -1 || contentEnd <= contentStart) return text;
        return text.substring(contentStart + 1, contentEnd).trim();
    }

    /**
     * LLM 返回的工具调用指令。
     *
     * @param tool  工具名称
     * @param input 工具输入参数
     */
    public record ToolCall(String tool, String input) {}

}
