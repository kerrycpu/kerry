package com.example.demo.ilink;

import com.example.demo.agent.AgentDispatcher;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.TextItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * MessageProcessingService 消息异步提交与顺序处理测试。
 */
class MessageProcessingServiceTest {

    private ExecutorService executor;

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /**
     * submit 应立即返回而不等待业务处理完成。
     */
    @Test
    void submitReturnsWithoutWaitingForBusinessProcessing() throws Exception {
        executor = Executors.newSingleThreadExecutor();
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        CountDownLatch processingStarted = new CountDownLatch(1);
        CountDownLatch releaseProcessing = new CountDownLatch(1);
        doAnswer(invocation -> {
            processingStarted.countDown();
            releaseProcessing.await(2, TimeUnit.SECONDS);
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTimeout(Duration.ofMillis(300),
                () -> assertTrue(service.submit(message(1, "user"), client)));
        assertTrue(processingStarted.await(1, TimeUnit.SECONDS));
        releaseProcessing.countDown();
    }

    /**
     * 同一用户消息应按提交顺序严格串行处理（无重叠时不合并）。
     */
    @Test
    void sameUserMessagesRunStrictlyInSubmissionOrder() throws Exception {
        executor = Executors.newFixedThreadPool(4);
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        CountDownLatch firstFinished = new CountDownLatch(1);
        CountDownLatch secondFinished = new CountDownLatch(1);
        List<Long> order = new CopyOnWriteArrayList<>();

        doAnswer(invocation -> {
            WeixinMessage message = invocation.getArgument(0);
            order.add(message.getMessage_id());
            if (message.getMessage_id() == 1L) {
                firstFinished.countDown();
            } else {
                secondFinished.countDown();
            }
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTrue(service.submit(textMessage(1, "same-user", "第一条"), client));
        assertTrue(firstFinished.await(1, TimeUnit.SECONDS));
        // process() 在 dispatch 返回后还会 peek 追加消息；若此时立刻提交第二条会被合并并 skip。
        // 等首条完全出队后再提交，断言「无重叠时」的严格串行。
        Thread.sleep(150);
        assertTrue(service.submit(textMessage(2, "same-user", "第二条"), client));
        assertTrue(secondFinished.await(2, TimeUnit.SECONDS));
        assertEquals(List.of(1L, 2L), order);
    }

    /**
     * 追加消息已在队列中时，dispatch 前合并，只处理一次。
     */
    @Test
    void mergesPendingFollowUpBeforeReply() throws Exception {
        executor = Executors.newSingleThreadExecutor();
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        CountDownLatch dispatchFinished = new CountDownLatch(1);
        List<String> dispatchedTexts = new CopyOnWriteArrayList<>();

        doAnswer(invocation -> {
            WeixinMessage message = invocation.getArgument(0);
            dispatchedTexts.add(extractText(message));
            dispatchFinished.countDown();
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTrue(service.submit(textMessage(1, "user", "帮我规划北京行程"), client));
        assertTrue(service.submit(textMessage(2, "user", "酒店要便宜的"), client));

        assertTrue(dispatchFinished.await(2, TimeUnit.SECONDS));

        assertEquals(1, dispatchedTexts.size());
        assertTrue(dispatchedTexts.getFirst().contains("帮我规划北京行程"));
        assertTrue(dispatchedTexts.getFirst().contains("[用户追加] 酒店要便宜的"));
        verify(dispatcher, times(1)).dispatch(any(), same(client));
    }

    /**
     * dispatch 期间收到追加时，合并后再次 dispatch。
     */
    @Test
    void mergesPendingFollowUpDuringDispatch() throws Exception {
        executor = Executors.newFixedThreadPool(2);
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        CountDownLatch insideDispatch = new CountDownLatch(1);
        CountDownLatch releaseDispatch = new CountDownLatch(1);
        List<String> dispatchedTexts = new CopyOnWriteArrayList<>();

        doAnswer(invocation -> {
            WeixinMessage message = invocation.getArgument(0);
            dispatchedTexts.add(extractText(message));
            if (dispatchedTexts.size() == 1) {
                insideDispatch.countDown();
                releaseDispatch.await(2, TimeUnit.SECONDS);
            }
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTrue(service.submit(textMessage(1, "user", "帮我规划北京行程"), client));
        assertTrue(insideDispatch.await(1, TimeUnit.SECONDS));
        assertTrue(service.submit(textMessage(2, "user", "酒店要便宜的"), client));

        releaseDispatch.countDown();
        Thread.sleep(300);

        assertEquals(2, dispatchedTexts.size());
        assertEquals("帮我规划北京行程", dispatchedTexts.get(0));
        assertTrue(dispatchedTexts.get(1).contains("[用户追加] 酒店要便宜的"));
    }

    @Test
    void differentUsersCanRunConcurrently() throws Exception {
        executor = Executors.newFixedThreadPool(2);
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        doAnswer(invocation -> {
            bothStarted.countDown();
            release.await(2, TimeUnit.SECONDS);
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTrue(service.submit(message(1, "user-1"), client));
        assertTrue(service.submit(message(2, "user-2"), client));
        assertTrue(bothStarted.await(1, TimeUnit.SECONDS));
        release.countDown();
    }

    /**
     * 处理失败不应阻塞同一用户下一条消息。
     */
    @Test
    void failureDoesNotBlockNextMessageFromSameUser() throws Exception {
        executor = Executors.newFixedThreadPool(2);
        AgentDispatcher dispatcher = mock(AgentDispatcher.class);
        ILinkClient client = mock(ILinkClient.class);
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch secondFinished = new CountDownLatch(1);

        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new IOException("first failed");
            }
            secondFinished.countDown();
            return null;
        }).when(dispatcher).dispatch(any(), same(client));
        MessageProcessingService service =
                new MessageProcessingService(dispatcher, executor, 10);

        assertTrue(service.submit(message(1, "user"), client));
        assertTrue(service.submit(message(2, "user"), client));

        assertTrue(secondFinished.await(1, TimeUnit.SECONDS));
        assertEquals(2, calls.get());
        verify(client).sendText("user", "系统当前繁忙，请稍后重试");
    }

    private WeixinMessage message(long id, String userId) {
        return textMessage(id, userId, null);
    }

    private WeixinMessage textMessage(long id, String userId, String text) {
        WeixinMessage message = new WeixinMessage();
        message.setMessage_id(id);
        message.setFrom_user_id(userId);
        message.setCreate_time_ms(System.currentTimeMillis());
        if (text != null) {
            MessageItem item = new MessageItem();
            TextItem textItem = new TextItem();
            textItem.setText(text);
            item.setText_item(textItem);
            message.setItem_list(List.of(item));
        }
        return message;
    }

    private static String extractText(WeixinMessage message) {
        if (message.getItem_list() == null) {
            return "";
        }
        for (MessageItem item : message.getItem_list()) {
            if (item.getText_item() != null && item.getText_item().getText() != null) {
                return item.getText_item().getText();
            }
        }
        return "";
    }
}
