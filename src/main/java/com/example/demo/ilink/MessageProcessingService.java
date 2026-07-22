package com.example.demo.ilink;

import com.example.demo.agent.AgentDispatcher;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

/**
 * 微信消息异步处理服务：限流排队、按用户串行、委托 Agent 分发。
 *
 * <p>不同用户的消息可并发处理；同一用户的消息按提交顺序依次执行，避免乱序回复。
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
    /**
     * SDK 回调 → 此方法 → 拿通行证(Semaphore) → 加入用户 CompletableFuture 链 → process()。
     * 返回 false = 队列满，调用方应发"系统繁忙"。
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

        try {
            CompletableFuture<Void> next = userChains.compute(userId, (key, previous) -> {
                CompletableFuture<Void> ready = previous == null
                        ? CompletableFuture.completedFuture(null)
                        : previous.handle((ignored, error) -> null);
                return ready.thenRunAsync(
                        () -> process(message, client, callbackNanos, callbackMillis),
                        messageTaskExecutor);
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
            log.error("提交异步消息任务失败: userId={}, messageId={}",
                    userId, message.getMessage_id(), error);
            return false;
        }
    }

    /** CompletableFuture 链 → 此方法（线程池执行）→ agentDispatcher.dispatch() 真正处理消息 */
    private void process(
            WeixinMessage message,
            ILinkClient client,
            long callbackNanos,
            long callbackMillis) {
        String userId = normalizedUserId(message);
        String messageId = String.valueOf(message.getMessage_id());
        MDC.put("messageId", messageId);
        MDC.put("userId", userId);

        long processingStart = System.nanoTime();
        long queueMs = elapsedMillis(callbackNanos);
        long receiveMs = message.getCreate_time_ms() == null
                ? -1
                : Math.max(0, callbackMillis - message.getCreate_time_ms());

        log.info("LATENCY stage=message_start receiveMs={} queueMs={}", receiveMs, queueMs);
        try {
            agentDispatcher.dispatch(message, client);
        } catch (Exception error) {
            log.error("消息处理失败: {}", error.getMessage(), error);
            notifyBusy(client, userId);
        } finally {
            log.info("LATENCY stage=message_end processingMs={} totalMs={}",
                    elapsedMillis(processingStart), elapsedMillis(callbackNanos));
            MDC.remove("messageId");
            MDC.remove("userId");
        }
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
}
