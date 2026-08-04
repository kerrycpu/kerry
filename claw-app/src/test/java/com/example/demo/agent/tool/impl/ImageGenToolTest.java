package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.image.GenerationResult;
import com.example.demo.service.image.ImageGenerationService;
import com.example.demo.service.reply.ReplyService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ImageGenTool 异步生图工具测试。
 */
class ImageGenToolTest {

    private ImageGenerationService imageService;
    private ContextMemory contextMemory;
    private ReplyService replyService;
    private ILinkClient client;
    private ImageGenTool tool;

    @BeforeEach
    void setUp() {
        imageService = mock(ImageGenerationService.class);
        contextMemory = mock(ContextMemory.class);
        replyService = mock(ReplyService.class);
        client = mock(ILinkClient.class);
        tool = new ImageGenTool(imageService, contextMemory, replyService, Runnable::run);
    }

    @Test
    void execute_rejectsBlankPrompt() {
        assertTrue(tool.execute("user", "  ").startsWith("错误："));
        verifyNoInteractions(imageService);
    }

    @Test
    void execute_submitsAsyncTaskMessage() {
        when(contextMemory.getReplyClient("user")).thenReturn(client);
        when(imageService.generate("一只猫")).thenReturn(
                GenerationResult.success(List.of(new byte[]{1, 2, 3})));

        String ack = tool.execute("user", "{\"prompt\":\"一只猫\"}");

        assertTrue(ack.contains("已提交"));
        verify(contextMemory).markOutboundInFlight("user");
        verify(imageService).generate("一只猫");
    }

    @Test
    void execute_sendsImageWhenClientAvailable() throws Exception {
        when(contextMemory.getReplyClient("user")).thenReturn(client);
        when(imageService.generate("sunset")).thenReturn(
                GenerationResult.success(List.of(new byte[]{9, 9, 9})));

        tool.execute("user", "sunset");

        verify(client).sendImage(eq("user"), any(), eq("generated.png"), eq(""));
        verify(contextMemory).clearOutboundInFlight("user");
    }

    @Test
    void execute_fallbackToMemoryWhenNoClient() {
        when(contextMemory.getReplyClient("user")).thenReturn(null);
        when(imageService.generate("tree")).thenReturn(
                GenerationResult.success(List.of(new byte[]{7})));

        tool.execute("user", "tree");

        verify(contextMemory).saveOutboundImages(eq("user"), anyList());
    }
}
