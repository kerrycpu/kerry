package com.example.demo.agent.llm;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ToolCallParser 工具调用 JSON 解析测试。
 */
class ToolCallParserTest {

    private final ToolCallParser parser = new ToolCallParser(new ObjectMapper());

    /**
     * 应正确解析含转义字符的 JSON。
     */
    @Test
    void parsesEscapedJsonInput() {
        ToolCallParser.ToolCall result =
                parser.parse("{\"tool\":\"weather\",\"input\":\"北京\\n海淀区 \\\"今天\\\"\"}");

        assertNotNull(result);
        assertEquals("weather", result.tool());
        assertEquals("北京\n海淀区 \"今天\"", result.input());
    }

    /**
     * 应解析代码块中的 JSON。
     */
    @Test
    void parsesJsonInsideCodeFence() {
        ToolCallParser.ToolCall result =
                parser.parse("```json\n{\"tool\":\"weather\",\"input\":\"上海\"}\n```");

        assertNotNull(result);
        assertEquals("weather", result.tool());
        assertEquals("上海", result.input());
    }

    /**
     * 普通文本与无效 JSON 应返回 null。
     */
    @Test
    void ignoresNormalTextAndInvalidJson() {
        assertNull(parser.parse("北京今天晴朗"));
        assertNull(parser.parse("{\"tool\":\"weather\",\"input\":}"));
        assertNull(parser.parse("{\"input\":\"北京\"}"));
    }
}
