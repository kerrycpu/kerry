package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.drawio.DrawioMcpClient;
import com.example.demo.service.drawio.MermaidRenderService;
import com.example.demo.service.reply.ReplyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DrawioToolTest {

    @Mock
    private DrawioMcpClient mcpClient;
    @Mock
    private MermaidRenderService mermaidRenderService;
    @Mock
    private ContextMemory contextMemory;
    @Mock
    private ReplyService replyService;
    @Mock
    private Executor imageOutboundExecutor;

    private DrawioTool tool;

    @BeforeEach
    void setUp() {
        lenient().when(mcpClient.isEnabled()).thenReturn(true);
        lenient().doAnswer(inv -> {
            Runnable r = inv.getArgument(0);
            r.run();
            return null;
        }).when(imageOutboundExecutor).execute(any(Runnable.class));
        tool = new DrawioTool(
                mcpClient, mermaidRenderService, contextMemory, replyService,
                imageOutboundExecutor, new ObjectMapper(), "image", true);
    }

    @Test
    void create_withMermaid_submitsAsyncRender() {
        when(mermaidRenderService.renderPng(contains("sequenceDiagram")))
                .thenReturn(new byte[]{1, 2, 3});

        String result = tool.execute("user1", """
                {"action":"create","diagram_type":"sequence","mermaid":"sequenceDiagram\\nA->>B: hi"}""");

        assertTrue(result.contains("正在生成"));
        assertTrue(result.contains("SUCCESS"));
        verify(mcpClient, never()).callTool(eq("open_drawio_mermaid"), anyString());
        verify(contextMemory).markOutboundInFlight("user1");
    }

    @Test
    void create_withDescription_parsesLocallyWithoutLlm() {
        when(mermaidRenderService.renderPng(anyString())).thenReturn(new byte[]{9});

        tool.execute("user1", """
                {"action":"create","diagram_type":"flowchart","description":"打开登录页→输入密码→进入首页"}""");

        verify(mermaidRenderService).renderPng(argThat(m ->
                m.contains("打开登录页") && m.startsWith("flowchart TD")));
    }

    @Test
    void create_linkMode_callsDrawioMcp() {
        tool = new DrawioTool(
                mcpClient, mermaidRenderService, contextMemory, replyService,
                imageOutboundExecutor, new ObjectMapper(), "link", false);
        when(mcpClient.callTool(eq("open_drawio_mermaid"), anyString()))
                .thenReturn("https://app.diagrams.net/...");

        String result = tool.execute("""
                {"action":"create","diagram_type":"sequence","mermaid":"sequenceDiagram\\nA->>B: hi"}""");

        assertTrue(result.contains("draw.io"));
        verify(mcpClient).callTool(eq("open_drawio_mermaid"), anyString());
        verify(mermaidRenderService, never()).renderPng(anyString());
    }

    @Test
    void search_callsSearchShapes() {
        when(mcpClient.callTool(eq("search_shapes"), contains("aws lambda")))
                .thenReturn("[aws lambda icon]");

        String result = tool.execute("""
                {"action":"search","query":"aws lambda"}""");

        assertTrue(result.contains("aws lambda icon"));
    }
}
