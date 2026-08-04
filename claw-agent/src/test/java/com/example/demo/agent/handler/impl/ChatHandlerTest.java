package com.example.demo.agent.handler.impl;



import com.example.demo.agent.AgentContext;

import com.example.demo.agent.handler.support.FileFlowService;
import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.service.file.FileExtractionService;
import com.example.demo.service.reply.ReplyService;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.llm.LlmService.ChatResult;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.trace.AgentTraceRecorder;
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

    private MemoryService memoryService;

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

        memoryService = new MemoryService(clock, Duration.ofHours(1), 100);

        contextMemory = new ContextMemory(clock, Duration.ofHours(1), 100);

        ImageFlowService imageFlowService = new ImageFlowService(
                llmClient, contextMemory, taskScheduler, clock, Duration.ofSeconds(30));
        FileFlowService fileFlowService = new FileFlowService(
                contextMemory, mock(FileExtractionService.class), llmService,
                taskScheduler, clock, Duration.ofSeconds(15));
        handler = new ChatHandler(llmService, memoryService, contextMemory, replyService,
                imageFlowService, fileFlowService, mock(AgentTraceRecorder.class), 10_485_760, null,
                Runnable::run);

    }



    @Test

    void plainText_callsLlmAndReply() throws Exception {

        when(llmService.chat(eq("user"), eq("你好"), eq("你好"), any(), any()))
                .thenReturn(ChatResult.success("你好！"));



        handler.handle(textContext("user", "你好"));



        verify(replyService).replyPreferringVoice(anyString(), any(ReplySender.class), eq("你好！"), eq(false), eq(Optional.empty()));

    }



    @Test

    void appliesVoiceReplyOptionsFromTool() throws Exception {

        when(llmService.chat(eq("user"), eq("用童声自我介绍"), eq("用童声自我介绍"), any(), any()))
                .thenReturn(ChatResult.success("你好，我是柯政。"));

        contextMemory.setVoiceReplyOptions("user",

                com.example.demo.agent.memory.VoiceReplyOptions.enabled(Optional.empty()));



        handler.handle(textContext("user", "用童声自我介绍"));



        verify(replyService).replyPreferringVoice(anyString(), any(ReplySender.class), eq("你好，我是柯政。"), eq(true), eq(Optional.empty()));

    }



    @Test

    void imageMessage_usesVisualModelStoresDescriptionAndSchedulesTimeout() throws Exception {

        when(llmClient.call(anyString(), any()))

                .thenReturn(LlmResponse.text("一张收据，苹果5元"));



        handler.handle(imageContext("user"));



        verify(llmClient).call(contains("描述图片"), any());

        verify(client).sendText(eq("user"), contains("图片1分析完成"));

        verify(taskScheduler).schedule(any(Runnable.class), any(Instant.class));

        assertEquals(1, contextMemory.countPendingImages("user"));

    }



    @Test

    void textAfterMultipleImages_mergesAllDescriptions() throws Exception {

        when(llmClient.call(anyString(), any()))

                .thenReturn(LlmResponse.text("描述A"), LlmResponse.text("描述B"));

        when(llmService.chat(eq("user"), eq("比较这两张图"), contains("【图1】"), any(), any()))
                .thenReturn(ChatResult.success("合并回答"));



        handler.handle(imageContext("user"));

        handler.handle(imageContext("user"));

        handler.handle(textContext("user", "比较这两张图"));



        verify(llmService).chat(eq("user"), eq("比较这两张图"),
                argThat(content -> content.contains("描述A") && content.contains("描述B")),
                any(), any());

        verify(replyService).replyPreferringVoice(anyString(), any(ReplySender.class), eq("合并回答"), eq(false), eq(Optional.empty()));

        assertEquals(0, contextMemory.countPendingImages("user"));

    }



    @Test

    void skipsReplyWhenPendingMessageDetected() throws Exception {

        when(llmService.chat(eq("user"), eq("你好"), eq("你好"), any(), any()))
                .thenReturn(ChatResult.success("你好呀"));



        AgentContext ctx = new AgentContext(

                "user", "你好", client, null, null, 0, 8000, null, null, null,

                () -> true);



        handler.handle(ctx);



        verify(replyService, never()).replyPreferringVoice(anyString(), any(ReplySender.class), anyString(), anyBoolean(), any());

    }



    @Test

    void llmFailure_returnsErrorReply() throws Exception {

        when(llmService.chat(eq("user"), eq("你好"), eq("你好"), any(), any()))
                .thenReturn(ChatResult.failure());



        handler.handle(textContext("user", "你好"));



        verify(replyService).replyPreferringVoice(anyString(), any(ReplySender.class), eq("AI 服务暂时不可用"), eq(false), eq(Optional.empty()));

    }



    private AgentContext imageContext(String userId) {

        return new AgentContext(userId, "[图片消息]", client, new byte[]{1, 2, 3}, null, 0, 8000, null, null, null);

    }



    private AgentContext textContext(String userId, String text) {

        return new AgentContext(userId, text, client, null, null, 0, 8000, null, null, null);

    }

}


