package com.example.demo.ilink;

import com.example.demo.agent.AgentDispatcher;
import com.example.demo.agent.PendingMessageCheck;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.TextItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 微信消息异步处理服务：限流排队、按用户串行、委托 Agent 分发。
 *
 * <p>不同用户的消息可并发处理；同一用户的消息按提交顺序依次执行，避免乱序回复。
 * 回复前检查同用户排队消息，若有追加则合并后重新处理，避免先返回过时结果。
 * 待处理任务数受 {@code agent.message.max-pending} 限制，超出容量时拒绝新消息。</p>
 */
@Slf4j
@Service
public class MessageProcessingService {

    private final AgentDispatcher agentDispatcher;
    private final Executor messageTaskExecutor;
    private final Semaphore pendingSlots;
    private final ConcurrentMap<String, CompletableFuture<Void>> userChains =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConcurrentLinkedQueue<PendingEntry>> pendingByUser =
            new ConcurrentHashMap<>();

    /**
     * 构造消息处理服务并初始化并发控制参数。
     *
     * @param agentDispatcher 消息分发入口，负责路由到具体 Handler
     * @param messageTaskExecutor 异步执行消息的线程池
     * @param maxPending 最大待处理消息数，对应配置 {@code agent.message.max-pending}
     * @throws IllegalArgumentException 当 {@code maxPending} 小于 1 时
     */
    public MessageProcessingService(
            AgentDispatcher agentDispatcher,
            @Qualifier("messageTaskExecutor") Executor messageTaskExecutor,
            @Value("${agent.message.max-pending:500}") int maxPending) {
        if (maxPending < 1) {
            throw new IllegalArgumentException("agent.message.max-pending 必须大于 0");
        }
        this.agentDispatcher = agentDispatcher;
        this.messageTaskExecutor = messageTaskExecutor;
        this.pendingSlots = new Semaphore(maxPending);
    }

    /**
     * 快速提交消息：不同用户并发，同一用户按提交顺序串行处理。
     *
     * @param message 待处理的微信消息
     * @param client 用于失败时向用户发送繁忙提示的 iLink 客户端
     * @return {@code true} 表示已成功入队；{@code false} 表示系统已达到待处理容量或提交失败
     */
    public boolean submit(WeixinMessage message, ILinkClient client) {
        if (!pendingSlots.tryAcquire()) {
            log.warn("LATENCY stage=queue_rejected userId={} messageId={} reason=capacity",
                    message.getFrom_user_id(), message.getMessage_id());
            return false;
        }

        String userId = normalizedUserId(message);
        long callbackNanos = System.nanoTime();
        long callbackMillis = System.currentTimeMillis();
        PendingEntry entry = new PendingEntry(message, client, callbackNanos, callbackMillis);

        try {
            pendingByUser.computeIfAbsent(userId, ignored -> new ConcurrentLinkedQueue<>()).offer(entry);

            CompletableFuture<Void> next = userChains.compute(userId, (key, previous) -> {
                CompletableFuture<Void> ready = previous == null
                        ? CompletableFuture.completedFuture(null)
                        : previous.handle((ignored, error) -> null);
                return ready.thenRunAsync(() -> process(entry), messageTaskExecutor);
            });

            next.whenComplete((ignored, error) -> {
                pendingSlots.release();
                userChains.remove(userId, next);
                if (error != null) {
                    log.error("异步消息任务执行失败: userId={}, messageId={}",
                            userId, message.getMessage_id(), error);
                    notifyBusy(client, userId);
                }
            });
            return true;
        } catch (RuntimeException error) {
            pendingSlots.release();
            removePendingEntry(userId, entry);
            log.error("提交异步消息任务失败: userId={}, messageId={}",
                    userId, message.getMessage_id(), error);
            return false;
        }
    }

    /** CompletableFuture 链 → 此方法（线程池执行）→ agentDispatcher.dispatch() 真正处理消息 */
    private void process(PendingEntry entry) {
        if (entry.skipped.get()) {
            log.debug("跳过已合并的排队消息 messageId={}", entry.message.getMessage_id());
            removePendingEntry(normalizedUserId(entry.message), entry);
            return;
        }

        WeixinMessage message = entry.message;
        ILinkClient client = entry.client;
        String userId = normalizedUserId(message);
        String messageId = String.valueOf(message.getMessage_id());
        MDC.put("messageId", messageId);
        MDC.put("userId", userId);

        long processingStart = System.nanoTime();
        long queueMs = elapsedMillis(entry.callbackNanos);
        long receiveMs = message.getCreate_time_ms() == null
                ? -1
                : Math.max(0, entry.callbackMillis - message.getCreate_time_ms());

        log.info("LATENCY stage=message_start receiveMs={} queueMs={}", receiveMs, queueMs);
        try {
            dispatchWithFollowUpMerge(entry);
        } catch (Exception error) {
            log.error("消息处理失败: {}", error.getMessage(), error);
            notifyBusy(client, userId);
        } finally {
            removePendingEntry(userId, entry);
            log.info("LATENCY stage=message_end processingMs={} totalMs={}",
                    elapsedMillis(processingStart), elapsedMillis(entry.callbackNanos));
            MDC.remove("messageId");
            MDC.remove("userId");
        }
    }

    /**
     * 合并排队追加消息后 dispatch；dispatch 期间若有新追加则跳过回复并重处理。
     */
    private void dispatchWithFollowUpMerge(PendingEntry entry) throws Exception {
        String userId = normalizedUserId(entry.message);
        try {
            while (true) {
                PendingMessageCheck.set(() -> peekPendingUserMessage(userId, entry) != null);
                WeixinMessage merged = mergePendingBeforeDispatch(entry);
                agentDispatcher.dispatch(merged, entry.client);
                if (peekPendingUserMessage(userId, entry) == null) {
                    return;
                }
                log.info("dispatch 期间收到用户追加，合并重处理 userId={}", userId);
            }
        } finally {
            PendingMessageCheck.clear();
        }
    }

    /**
     * 在 dispatch 之前合并同用户已排队的追加消息。
     *
     * @param entry 当前处理条目
     * @return 合并后的消息；无追加时返回原消息
     */
    private WeixinMessage mergePendingBeforeDispatch(PendingEntry entry) {
        WeixinMessage current = entry.message;
        String userId = normalizedUserId(current);
        while (true) {
            String pendingText = peekPendingUserMessage(userId, entry);
            if (pendingText == null) {
                return current;
            }
            drainPendingUserMessage(userId, entry);
            current = mergeMessage(current, pendingText);
            log.info("检测到用户追加消息，合并后处理 userId={} messageId={}",
                    userId, current.getMessage_id());
        }
    }

    /**
     * 查看同用户队列中排在本条消息之后的下一条待处理文本。
     *
     * @param userId  用户 ID
     * @param current 当前正在处理的消息条目
     * @return 追加消息文本；无排队追加时返回 null
     */
    private String peekPendingUserMessage(String userId, PendingEntry current) {
        ConcurrentLinkedQueue<PendingEntry> queue = pendingByUser.get(userId);
        if (queue == null) {
            return null;
        }
        boolean afterCurrent = false;
        for (PendingEntry entry : queue) {
            if (entry == current) {
                afterCurrent = true;
                continue;
            }
            if (afterCurrent && !entry.skipped.get()) {
                String text = extractMessageText(entry.message);
                return text == null || text.isBlank() ? null : text;
            }
        }
        return null;
    }

    /**
     * 跳过队列中下一条追加消息，避免 CompletableFuture 链重复处理。
     *
     * @param userId  用户 ID
     * @param current 当前正在处理的消息条目
     * @return 被跳过的条目；无则 null
     */
    private PendingEntry drainPendingUserMessage(String userId, PendingEntry current) {
        ConcurrentLinkedQueue<PendingEntry> queue = pendingByUser.get(userId);
        if (queue == null) {
            return null;
        }
        boolean afterCurrent = false;
        for (PendingEntry entry : queue) {
            if (entry == current) {
                afterCurrent = true;
                continue;
            }
            if (afterCurrent && !entry.skipped.get()) {
                entry.skipped.set(true);
                return entry;
            }
        }
        return null;
    }

    private void removePendingEntry(String userId, PendingEntry entry) {
        pendingByUser.computeIfPresent(userId, (key, queue) -> {
            queue.remove(entry);
            return queue.isEmpty() ? null : queue;
        });
    }

    private static WeixinMessage mergeMessage(WeixinMessage base, String pendingText) {
        String baseText = extractMessageText(base);
        String mergedText = (baseText == null || baseText.isBlank() ? "" : baseText)
                + "\n[用户追加] " + pendingText;

        WeixinMessage merged = new WeixinMessage();
        merged.setMessage_id(base.getMessage_id());
        merged.setFrom_user_id(base.getFrom_user_id());
        merged.setCreate_time_ms(base.getCreate_time_ms());

        MessageItem textItem = new MessageItem();
        TextItem text = new TextItem();
        text.setText(mergedText);
        textItem.setText_item(text);
        merged.setItem_list(List.of(textItem));
        return merged;
    }

    private static String extractMessageText(WeixinMessage message) {
        List<MessageItem> items = message.getItem_list();
        if (items == null) {
            return null;
        }
        for (MessageItem item : items) {
            if (item.getText_item() != null) {
                return item.getText_item().getText();
            }
        }
        return null;
    }

    private String normalizedUserId(WeixinMessage message) {
        String userId = message.getFrom_user_id();
        return userId == null || userId.isBlank() ? "unknown" : userId;
    }

    private void notifyBusy(ILinkClient client, String userId) {
        try {
            client.sendText(userId, "系统当前繁忙，请稍后重试");
        } catch (IOException sendError) {
            log.error("发送繁忙提示失败: {}", sendError.getMessage(), sendError);
        }
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private static final class PendingEntry {
        private final WeixinMessage message;
        private final ILinkClient client;
        private final long callbackNanos;
        private final long callbackMillis;
        private final AtomicBoolean skipped = new AtomicBoolean(false);

        private PendingEntry(
                WeixinMessage message,
                ILinkClient client,
                long callbackNanos,
                long callbackMillis) {
            this.message = message;
            this.client = client;
            this.callbackNanos = callbackNanos;
            this.callbackMillis = callbackMillis;
        }
    }
}
