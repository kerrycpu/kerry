package com.example.demo.agent.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 工具调用解析器——从 LLM 返回文本中提取工具调用请求
 */
@Slf4j
@Component
public class ToolCallParser {

    /** 尝试解析工具调用 JSON，不是工具调用则返回 null */
    public ToolCall parse(String text) {
        if (text == null) return null;

        String trimmed = text.trim();
        if (trimmed.startsWith("{") && trimmed.contains("\"tool\"")) {
            try {
                String tool = extract(trimmed, "\"tool\":\"", "\"");
                String input = extract(trimmed, "\"input\":\"", "\"");
                if (tool != null) {
                    log.info("解析到工具调用: {} → {}", tool, input);
                    return new ToolCall(tool, input != null ? input : "");
                }
            } catch (Exception e) {
                log.warn("解析工具调用失败: {}", e.getMessage());
            }
        }
        return null;
    }

    private String extract(String source, String before, String after) {
        int start = source.indexOf(before);
        if (start == -1) return null;
        start += before.length();
        int end = source.indexOf(after, start);
        if (end == -1) return null;
        return source.substring(start, end);
    }

    public record ToolCall(String tool, String input) {}

}
