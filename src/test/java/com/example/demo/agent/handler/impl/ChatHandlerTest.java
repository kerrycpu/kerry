package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.llm.LlmService.ChatResult;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.reply.ReplyService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ChatHandler 对话消息处理逻辑测试。
 */
class ChatHandlerTest {

    private LlmService llmService;
    private LlmClient llmClient;
    private ILinkClient client;
    private ContextMemory contextMemory;
    private ReplyService replyService;
    private TaskScheduler taskScheduler;
    private ChatHandler handler;

    @BeforeEach
    void setUp() {
        llmService = mock(LlmService.class);
        llmClient = mock(LlmClient.class);
        client = mock(ILinkClient.class);
        replyService = mock(ReplyService.class);
        taskScheduler = mock(TaskScheduler.class);
        when(taskScheduler.schedule(any(Runnable.class), any(Instant.class)))
                .thenReturn(mock(ScheduledFuture.class));
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        contextMemory = new ContextMemory(clock, Duration.ofHours(1), 100);
        handler = new ChatHandler(llmService, llmClient, contextMemory, replyService,
                taskScheduler, clock, Duration.ofSeconds(30));
    }

    /**
     * 纯文本消息应调用 LLM 并通过 ReplyService 回复。
     */
    @Test
    void plainText_callsLlmAndReply() throws Exception {
        when(llmService.chat(eq("user"), eq("你好"), isNull()))
                .thenReturn(ChatResult.success("你好！"));

        handler.handle(textContext("user", "你好"));

        verify(replyService).replyPreferringVoice(any(), eq("你好！"), eq(false), eq(Optional.empty()));
    }

    /**
     * 应应用工具设置的语音回复选项。
     */
    @Test
    void appliesVoiceReplyOptionsFromTool() throws Exception {
        when(llmService.chat(eq("user"), eq("用童声自我介绍"), isNull()))
                .thenReturn(ChatResult.success("你好，我是柯政。"));
        contextMemory.setVoiceReplyOptions("user",
                com.example.demo.agent.memory.VoiceReplyOptions.enabled(Optional.empty()));

        handler.handle(textContext("user", "用童声自我介绍"));

        verify(replyService).replyPreferringVoice(any(), eq("你好，我是柯政。"), eq(true), eq(Optional.empty()));
    }

    /**
     * 图片消息应调用视觉模型、存储描述并调度超时。
     */
    @Test
    void imageMessage_usesVisualModelStoresDescriptionAndSchedulesTimeout() throws Exception {
        when(llmClient.call(anyString(), any()))
                .thenReturn("一张收据，苹果5元");

        handler.handle(imageContext("user"));

        verify(llmClient).call(contains("描述图片"), any());
        verify(client).sendText(eq("user"), contains("图片1分析完成"));
        verify(taskScheduler).schedule(any(Runnable.class), any(Instant.class));
        assertEquals(1, contextMemory.countPendingImages("user"));
    }

    /**
     * 多张图片后的文本消息应合并所有图片描述。
     */
    @Test
    void textAfterMultipleImages_mergesAllDescriptions() throws Exception {
        when(llmClient.call(anyString(), any())).thenReturn("描述A", "描述B");
        when(llmService.chat(eq("user"), contains("【图1】"), isNull()))
                .thenReturn(ChatResult.success("合并回答"));

        handler.handle(imageContext("user"));
        handler.handle(imageContext("user"));
        handler.handle(textContext("user", "比较这两张图"));

        verify(llmService).chat(eq("user"), contains("描述A"), isNull());
        verify(llmService).chat(eq("user"), contains("描述B"), isNull());
        verify(replyService).replyPreferringVoice(any(), eq("合并回答"), eq(false), eq(Optional.empty()));
        assertEquals(0, contextMemory.countPendingImages("user"));
    }

    /**
     * LLM 失败时应返回错误提示。
     */
    @Test
    void llmFailure_returnsErrorReply() throws Exception {
        when(llmService.chat(anyString(), anyString(), isNull()))
                .thenReturn(ChatResult.failure());

        handler.handle(textContext("user", "你好"));

        verify(replyService).replyPreferringVoice(any(), eq("AI 服务暂时不可用"), eq(false), eq(Optional.empty()));
    }

    private AgentContext imageContext(String userId) {
        return new AgentContext(userId, "[图片消息]", client, new byte[]{1, 2, 3}, null, 0, 8000);
    }

    private AgentContext textContext(String userId, String text) {
        return new AgentContext(userId, text, client, null, null, 0, 8000);
    }
}
