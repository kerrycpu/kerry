package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.reply.ReplyService;
import com.example.demo.service.search.ImageBytesOutcome;
import com.example.demo.service.search.SearchService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ImageSearchTool 异步图片搜索工具测试。
 */
class ImageSearchToolTest {

    private SearchService searchService;
    private ContextMemory contextMemory;
    private ReplyService replyService;
    private ILinkClient client;
    private ImageSearchTool tool;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        contextMemory = mock(ContextMemory.class);
        replyService = mock(ReplyService.class);
        client = mock(ILinkClient.class);
        tool = new ImageSearchTool(searchService, contextMemory, replyService, Runnable::run);
    }

    @Test
    void execute_rejectsBlankQuery() {
        assertTrue(tool.execute("user", " ").startsWith("错误："));
        verifyNoInteractions(searchService);
    }

    @Test
    void execute_submitsAsyncTaskMessage() {
        when(contextMemory.getReplyClient("user")).thenReturn(client);
        when(searchService.searchAndDownloadImages("cat photo", 3))
                .thenReturn(ImageBytesOutcome.success(List.of(new byte[]{1})));

        String ack = tool.execute("user", "{\"query\":\"cat photo\"}");

        assertTrue(ack.contains("已提交"));
        verify(contextMemory).markOutboundInFlight("user");
        verify(searchService).searchAndDownloadImages("cat photo", 3);
    }

    @Test
    void execute_sendsImageWhenClientAvailable() throws Exception {
        when(contextMemory.getReplyClient("user")).thenReturn(client);
        when(searchService.searchAndDownloadImages("panda", 3))
                .thenReturn(ImageBytesOutcome.success(List.of(new byte[]{5, 5})));

        tool.execute("user", "panda");

        verify(client).sendImage(eq("user"), any(), eq("search.png"), eq(""));
        verify(contextMemory).clearOutboundInFlight("user");
    }

    @Test
    void execute_fallbackToMemoryWhenNoClient() {
        when(contextMemory.getReplyClient("user")).thenReturn(null);
        when(searchService.searchAndDownloadImages("dog", 3))
                .thenReturn(ImageBytesOutcome.success(List.of(new byte[]{2})));

        tool.execute("user", "dog");

        verify(contextMemory).saveOutboundImages(eq("user"), anyList());
    }
}
