package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * FileWriteTool 出站文件生成测试。
 */
class FileWriteToolTest {

    private final ContextMemory contextMemory = mock(ContextMemory.class);
    private final FileWriteTool tool = new FileWriteTool(contextMemory, 1024);

    @Test
    void execute_savesOutboundFile() {
        String input = """
                {"content":"hello","fileName":"../notes.md"}
                """;
        assertTrue(tool.execute("u1", input).contains("notes.md"));
        verify(contextMemory).saveOutboundFile(eq("u1"), any(), eq("notes.md"));
    }

    @Test
    void execute_failsWithoutUserId() {
        assertTrue(tool.execute(null, """
                {"content":"x","fileName":"a.txt"}
                """).startsWith("错误"));
        verifyNoInteractions(contextMemory);
    }

    @Test
    void execute_rejectsOversizedContent() {
        String big = "x".repeat(2000);
        assertTrue(tool.execute("u1", """
                {"content":"%s","fileName":"big.txt"}
                """.formatted(big)).contains("文件内容过大"));
    }
}
