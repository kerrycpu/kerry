package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.file.FileExtractionService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * FileReadTool 有状态暴露与读取测试。
 */
class FileReadToolTest {

    private final ContextMemory contextMemory = mock(ContextMemory.class);
    private final FileExtractionService fileExtractor = mock(FileExtractionService.class);
    private final FileReadTool tool = new FileReadTool(contextMemory, fileExtractor);

    @Test
    void supports_onlyWhenPendingFileExists() {
        when(contextMemory.hasPendingFile("u1")).thenReturn(true);
        assertTrue(tool.supports("u1", "帮我总结"));
        when(contextMemory.hasPendingFile("u1")).thenReturn(false);
        assertFalse(tool.supports("u1", "今天天气"));
    }

    @Test
    void execute_delegatesToExtractor() {
        when(contextMemory.getPendingFileBytes("u1")).thenReturn(new byte[]{1});
        when(contextMemory.getPendingFileName("u1")).thenReturn("a.txt");
        when(fileExtractor.extract("a.txt", new byte[]{1})).thenReturn("content");

        assertEquals("content", tool.execute("u1", "{}"));
        verify(fileExtractor).extract("a.txt", new byte[]{1});
    }
}
