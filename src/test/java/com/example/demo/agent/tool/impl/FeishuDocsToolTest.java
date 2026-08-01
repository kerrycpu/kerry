package com.example.demo.agent.tool.impl;

import com.example.demo.service.feishu.FeishuMcpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link FeishuDocsTool} 参数映射单测。
 */
class FeishuDocsToolTest {

    private FeishuMcpClient mcpClient;
    private FeishuDocsTool tool;

    @BeforeEach
    void setUp() {
        mcpClient = mock(FeishuMcpClient.class);
        when(mcpClient.isConfigured()).thenReturn(true);
        when(mcpClient.hasUserAccessToken()).thenReturn(false);
        tool = new FeishuDocsTool(mcpClient, new ObjectMapper(), "");
    }

    @Test
    void createDoc_createsThenAppendsContentAsChildren() {
        when(mcpClient.callTool(eq("create_doc"), anyString()))
                .thenReturn("{\"document\":{\"document_id\":\"docABC123XXXXXXXXXX\"}}");
        when(mcpClient.callTool(eq("manage_doc_block"), anyString())).thenReturn("ok");

        String result = tool.execute("""
                {"action":"create_doc","title":"笔记","content":"hello"}""");

        verify(mcpClient).callTool(eq("create_doc"), argThat(json -> json.contains("笔记")
                && !json.contains("content")));
        verify(mcpClient).callTool(eq("manage_doc_block"), argThat(json ->
                json.contains("\"document_id\":\"docABC123XXXXXXXXXX\"")
                        && json.contains("\"parent_block_id\":\"docABC123XXXXXXXXXX\"")
                        && json.contains("\"action\":\"create\"")
                        && json.contains("\"children\"")
                        && json.contains("\"text_run\"")
                        && json.contains("hello")
                        && !json.contains("\"doc_id\"")));
        assertTrue(result.contains("https://www.feishu.cn/docx/docABC123XXXXXXXXXX"));
        assertTrue(result.contains("OAuth"));
    }

    @Test
    void appendContent_mapsDocIdAndContentToChildren() {
        when(mcpClient.callTool(eq("manage_doc_block"), anyString())).thenReturn("ok");

        tool.execute("""
                {"action":"append_content","doc_id":"doc123XXXXXXXXXXXXXX","content":"# 标题\\n1. 第一条"}""");

        verify(mcpClient).callTool(eq("manage_doc_block"), argThat(json ->
                json.contains("\"document_id\":\"doc123XXXXXXXXXXXXXX\"")
                        && json.contains("\"parent_block_id\":\"doc123XXXXXXXXXXXXXX\"")
                        && json.contains("\"action\":\"create\"")
                        && json.contains("\"children\"")
                        && json.contains("\"block_type\":3")
                        && json.contains("标题")
                        && json.contains("\"block_type\":13")
                        && json.contains("第一条")
                        && !json.contains("\"doc_id\"")));
    }

    @Test
    void readDocMd_usesDocumentId() {
        when(mcpClient.callTool(eq("read_doc_markdown"), anyString())).thenReturn("md");

        tool.execute("""
                {"action":"read_doc_md","doc_id":"docReadXXXXXXXXXXXX"}""");

        verify(mcpClient).callTool(eq("read_doc_markdown"),
                argThat(json -> json.contains("\"document_id\":\"docReadXXXXXXXXXXXX\"")
                        && !json.contains("\"doc_id\"")));
    }

    @Test
    void manageFile_sendsDriveFileAction() {
        when(mcpClient.callTool(eq("manage_drive_file"), anyString())).thenReturn("ok");

        tool.execute("""
                {"action":"manage_file","node_token":"tok1","sub_action":"delete","file_type":"file"}""");

        verify(mcpClient).callTool(eq("manage_drive_file"),
                argThat(json -> json.contains("\"action\":\"delete\"")
                        && json.contains("\"type\":\"file\"")));
    }
}
