package com.example.demo.agent.handler.support;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.pending.PendingImage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;

/**
 * 图片识图、暂存与超时调度；与 iLink SDK 解耦，超时回调由调用方注入。
 */
@Slf4j
@Component
public class ImageFlowService {

    private final LlmClient llmClient;
    private final ContextMemory contextMemory;
    private final TaskScheduler taskScheduler;
    private final Clock clock;
    private final Duration imageWait;
    private final Map<String, Map<UUID, ScheduledFuture<?>>> imageTimeouts = new ConcurrentHashMap<>();
    /** 最近一张图片原始 bytes，供 OCR 等工具使用（用后即删） */
    private final Map<String, byte[]> lastImageBytes = new ConcurrentHashMap<>();

    public ImageFlowService(LlmClient llmClient, ContextMemory contextMemory,
                            @Qualifier("agentTaskScheduler") TaskScheduler taskScheduler,
                            Clock clock,
                            @Value("${agent.image.wait:PT30S}") Duration imageWait) {
        this.llmClient = llmClient;
        this.contextMemory = contextMemory;
        this.taskScheduler = taskScheduler;
        this.clock = clock;
        this.imageWait = imageWait;
    }

    public String analyzeImage(byte[] imageBytes) throws Exception {
        return llmClient.call(
                "请用不超过100个中文字符描述图片，覆盖关键文字、主要物体和场景。",
                imageBytes).content();
    }

    /**
     * 缓存最近一张图片的原始 bytes，供下游 Tool（如发票验真）或简历头像取用。
     *
     * @param userId     用户 ID
     * @param imageBytes 图片二进制；空则忽略
     */
    public void cacheLastImageBytes(String userId, byte[] imageBytes) {
        if (imageBytes != null && imageBytes.length > 0) {
            lastImageBytes.put(userId, imageBytes);
        }
    }

    /**
     * 查看最近图片 bytes，不删除（简历头像可复制后再决定是否消费）。
     *
     * @param userId 用户 ID
     * @return 最近一张图；没有时 null
     */
    public byte[] peekLastImageBytes(String userId) {
        return lastImageBytes.get(userId);
    }

    /**
     * 取出并删除最近图片 bytes（用后即删，不保留发票数据）。
     *
     * @param userId 用户 ID
     * @return 最近一张图；没有时 null
     */
    public byte[] takeLastImageBytes(String userId) {
        return lastImageBytes.remove(userId);
    }

    public boolean isPureImageMessage(String userMessage) {
        return userMessage.isBlank() || "[图片消息]".equals(userMessage);
    }

    public PendingImage storePureImage(String userId, String visualDesc) {
        return contextMemory.savePendingImage(userId, visualDesc);
    }

    public void scheduleTimeout(String userId, PendingImage pending, Consumer<PendingImage> onTimeout) {
        ScheduledFuture<?> future = taskScheduler.schedule(
                () -> fireTimeout(userId, pending, onTimeout),
                clock.instant().plus(imageWait));
        imageTimeouts
                .computeIfAbsent(userId, key -> new ConcurrentHashMap<>())
                .put(pending.id(), future);
    }

    public void cancelAllTimeouts(String userId) {
        Map<UUID, ScheduledFuture<?>> timeouts = imageTimeouts.remove(userId);
        if (timeouts == null) {
            return;
        }
        timeouts.values().forEach(future -> future.cancel(false));
    }

    public Duration imageWait() {
        return imageWait;
    }

    public String buildCombinedPrompt(String visualDesc, String userMessage) {
        return "用户发送了一张图片，视觉描述：\n"
                + visualDesc + "\n\n用户问题：" + userMessage;
    }

    public String buildMultiImagePrompt(List<PendingImage> images, String userMessage) {
        if (images.size() == 1) {
            PendingImage image = images.get(0);
            return buildCombinedPrompt(image.visualDesc(), userMessage);
        }
        StringBuilder sb = new StringBuilder("用户同时发送了").append(images.size()).append("张图片\n\n");
        for (PendingImage image : images) {
            sb.append("【图").append(image.sequence()).append("】\n")
                    .append(image.visualDesc()).append("\n\n");
        }
        sb.append("用户问题：").append(userMessage);
        return sb.toString();
    }

    private void fireTimeout(String userId, PendingImage expected, Consumer<PendingImage> onTimeout) {
        removeTimeoutHandle(userId, expected.id());
        PendingImage pending = contextMemory.takePendingImage(userId, expected.id());
        if (pending == null) {
            log.info("├─ [图片超时] 图片{} 已被消费，跳过", expected.sequence());
            return;
        }
        log.info("├─ [图片超时] user={} 图片{}", userId, pending.sequence());
        onTimeout.accept(pending);
    }

    private void removeTimeoutHandle(String userId, UUID imageId) {
        Map<UUID, ScheduledFuture<?>> timeouts = imageTimeouts.get(userId);
        if (timeouts == null) {
            return;
        }
        timeouts.remove(imageId);
        if (timeouts.isEmpty()) {
            imageTimeouts.remove(userId);
        }
    }
}
