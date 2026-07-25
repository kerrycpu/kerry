package com.example.demo.service.file.impl;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CompositeFileExtractor 文本解析测试。
 */
class CompositeFileExtractorTest {

    private final CompositeFileExtractor extractor = new CompositeFileExtractor(1024);

    @Test
    void extract_readsTxtFile() {
        byte[] bytes = "hello file".getBytes(StandardCharsets.UTF_8);
        assertEquals("hello file", extractor.extract("note.txt", bytes));
    }

    @Test
    void extract_rejectsOversizedFile() {
        byte[] bytes = new byte[2048];
        assertTrue(extractor.extract("big.txt", bytes).contains("文件过大"));
    }

    @Test
    void extract_rejectsUnsupportedType() {
        assertTrue(extractor.extract("data.zip", new byte[]{1}).contains("不支持"));
    }
}
