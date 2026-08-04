package com.example.demo.agent.memory.rag;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DocumentParserServiceTest {

    private final DocumentParserService parser = new DocumentParserService(500, 50);

    @Test
    void parseTxtFile() {
        StringBuilder sb = new StringBuilder();
        sb.append("第一章 概述\n\n");
        // 生成足够长的文本以产生多个分块
        for (int i = 0; i < 10; i++) {
            sb.append("这是第").append(i + 1).append("段内容，用于测试文档解析和分块功能。");
            sb.append("这里包含了一些基本信息，需要被正确地提取出来。");
            sb.append("文档分块应当保持段落的完整性，不应随意切断语义。\n\n");
        }
        String content = sb.toString();

        List<String> chunks = parser.parseAndChunk("test.txt", content.getBytes(StandardCharsets.UTF_8));

        assertFalse(chunks.isEmpty());
        assertTrue(chunks.size() >= 2, "长文本至少应该有2个分块");
        // 验证分块包含章节标题
        assertTrue(chunks.get(0).contains("概述") || chunks.get(0).contains("第一章"));
    }

    @Test
    void parseEmptyFile() {
        List<String> chunks = parser.parseAndChunk("empty.txt", new byte[0]);
        assertTrue(chunks.isEmpty());
    }

    @Test
    void parseNullFile() {
        List<String> chunks = parser.parseAndChunk(null, null);
        assertTrue(chunks.isEmpty());
    }

    @Test
    void unsupportedFileType() {
        List<String> chunks = parser.parseAndChunk("test.exe", "binary".getBytes(StandardCharsets.UTF_8));
        assertTrue(chunks.isEmpty());
    }

    @Test
    void shortTextSingleChunk() {
        String shortText = "这是一段很短的文本。";
        List<String> chunks = parser.parseAndChunk("note.txt", shortText.getBytes(StandardCharsets.UTF_8));

        assertFalse(chunks.isEmpty());
        assertEquals(1, chunks.size());
        assertTrue(chunks.get(0).contains("这是一段很短的文本"));
    }
}
