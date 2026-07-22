package com.example.demo.agent.memory;

import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话与媒体暂存内存：维护对话历史、图片视觉描述、原始媒体字节及 TTS 选项。
 *
 * <p>供 {@link com.example.demo.agent.llm.LlmService} 读取历史、
 * {@link com.example.demo.agent.handler.impl.ChatHandler} 管理图片超时，
 * 以及各 Tool 访问暂存媒体。</p>
 */
@Slf4j
@Component
public class ContextMemory {

    private static final int MAX_ROUNDS = 10;

    private final Map<String, Conversation> store = new HashMap<>();
    /** 每用户可暂存多张图片的描述，按到达顺序编号 */
    private final Map<String, List<PendingImage>> pendingImages = new ConcurrentHashMap<>();
    private final Map<String, byte[]> pendingImageData = new ConcurrentHashMap<>();
    private final Map<String, byte[]> pendingVoiceData = new ConcurrentHashMap<>();
    private final Map<String, VoiceReplyOptions> pendingVoiceReply = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;
    private final int maxUsers;

    /**
     * 构造会话内存组件。
     *
     * @param clock     系统时钟，用于 TTL 判断
     * @param memoryTtl 会话与暂存数据的过期时长
     * @param maxUsers  最大缓存用户数，超出时淘汰最久未访问会话
     */
    public ContextMemory(Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration memoryTtl,
            @Value("${agent.memory.max-users:1000}") int maxUsers) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
        this.maxUsers = maxUsers;
    }

    /**
     * 追加一轮 user/assistant 对话到历史，超出轮次上限时丢弃最早消息。
     *
     * @param userId       用户 ID
     * @param userMsg      用户消息文本
     * @param assistantMsg 助手回复文本
     */
    /** LlmService → 此方法：存一轮用户-AI 对话，超量自动裁最旧的 */
    public synchronized void append(String userId, String userMsg, String assistantMsg) {
        long now = clock.millis();
        removeExpiredConversations(now);
        Conversation current = store.get(userId);
        if (current == null && store.size() >= maxUsers) removeOldestConversation();
        List<Message> history = current == null ? new ArrayList<>()
                : new ArrayList<>(current.messages());
        history.add(new Message("user", userMsg));
        history.add(new Message("assistant", assistantMsg));
        int maxMessages = MAX_ROUNDS * 2;
        while (history.size() > maxMessages) { history.remove(0); history.remove(0); }
        store.put(userId, new Conversation(List.copyOf(history), now));
    }

    /**
     * 构建格式化的对话历史字符串，供 LLM prompt 使用。
     *
     * @param userId 用户 ID
     * @return 对话历史文本；无历史或已过期时返回空字符串
     */
    public synchronized String buildHistory(String userId) {
        Conversation c = store.get(userId);
        if (c == null) return "";
        long now = clock.millis();
        if (isExpired(c.lastAccessMillis(), now)) { store.remove(userId); return ""; }
        store.put(userId, c.touch(now));
        StringBuilder sb = new StringBuilder("对话历史：\n");
        for (Message msg : c.messages()) sb.append(msg.role()).append(": ").append(msg.content()).append("\n");
        return sb.toString();
    }

    /**
     * 取上一轮助手回复文字（用于 voice_repeat 朗读）。
     *
     * @param userId 用户 ID
     * @return 最近一条 assistant 消息；无历史时返回空字符串
     */
    public synchronized String getLastAssistantReply(String userId) {
        Conversation c = store.get(userId);
        if (c == null) return "";
        long now = clock.millis();
        if (isExpired(c.lastAccessMillis(), now)) { store.remove(userId); return ""; }
        for (int i = c.messages().size() - 1; i >= 0; i--) {
            Message msg = c.messages().get(i);
            if ("assistant".equals(msg.role())) return msg.content();
        }
        return "";
    }

    /**
     * 标记本轮 LLM 回复完成后需 TTS（由 voice_reply / voice_repeat 等 Tool 设置）。
     *
     * @param userId  用户 ID
     * @param options TTS 选项；{@code null} 时不写入
     */
    public void setVoiceReplyOptions(String userId, VoiceReplyOptions options) {
        if (userId != null && options != null) {
            pendingVoiceReply.put(userId, options);
        }
    }

    /**
     * 取出并清除本轮 TTS 选项（ChatHandler 发送前调用）。
     *
     * @param userId 用户 ID
     * @return 已设置的 TTS 选项；未设置时返回 {@code null}
     */
    public VoiceReplyOptions takeVoiceReplyOptions(String userId) {
        return userId == null ? null : pendingVoiceReply.remove(userId);
    }

    /**
     * 追加一张图片的视觉描述（不覆盖已有暂存）。
     *
     * @param userId     用户 ID
     * @param visualDesc 视觉模型生成的图片描述
     * @param client     iLink 客户端，供超时任务发送回复
     * @return 新创建的暂存图片记录
     */
    public PendingImage savePendingImage(String userId, String visualDesc, ILinkClient client) {
        removeExpiredPendingImages(clock.millis());
        List<PendingImage> list = pendingImages.computeIfAbsent(userId, k -> new ArrayList<>());
        synchronized (list) {
            int sequence = list.size() + 1;
            PendingImage pending = new PendingImage(
                    UUID.randomUUID(), sequence, visualDesc, client, clock.millis());
            list.add(pending);
            log.info(">>> [暂存] {} | 图片{} | id={} | {}字",
                    userId, sequence, pending.id(), visualDesc.length());
            return pending;
        }
    }

    /**
     * 统计用户当前暂存的图片数量。
     *
     * @param userId 用户 ID
     * @return 暂存图片数量
     */
    public int countPendingImages(String userId) {
        List<PendingImage> list = pendingImages.get(userId);
        if (list == null) return 0;
        synchronized (list) {
            return list.size();
        }
    }

    /**
     * 取出全部暂存图片并清空。
     *
     * @param userId 用户 ID
     * @return 暂存图片列表；无暂存时返回空列表
     */
    public List<PendingImage> takeAllPendingImages(String userId) {
        List<PendingImage> list = pendingImages.remove(userId);
        if (list == null || list.isEmpty()) return List.of();
        synchronized (list) {
            return List.copyOf(list);
        }
    }

    /**
     * 取出最早一张暂存图片。
     *
     * @param userId 用户 ID
     * @return 最早暂存的图片；无暂存时返回 {@code null}
     */
    /** ChatHandler → 此方法：取出暂存的图片视觉描述并删除（用于图文合并追问） */
    public PendingImage takePendingImage(String userId) {
        List<PendingImage> list = pendingImages.get(userId);
        if (list == null) return null;
        synchronized (list) {
            if (list.isEmpty()) {
                pendingImages.remove(userId, list);
                return null;
            }
            PendingImage pending = list.remove(0);
            if (list.isEmpty()) pendingImages.remove(userId, list);
            return pending;
        }
    }

    /**
     * 按 UUID 取出指定图片（超时任务 / 防误消费）。
     *
     * @param userId     用户 ID
     * @param expectedId 期望的图片 ID
     * @return 匹配的图片记录；不存在或已被消费时返回 {@code null}
     */
    public PendingImage takePendingImage(String userId, UUID expectedId) {
        List<PendingImage> list = pendingImages.get(userId);
        if (list == null) return null;
        synchronized (list) {
            for (Iterator<PendingImage> it = list.iterator(); it.hasNext(); ) {
                PendingImage pending = it.next();
                if (pending.id().equals(expectedId)) {
                    it.remove();
                    if (list.isEmpty()) pendingImages.remove(userId, list);
                    return pending;
                }
            }
        }
        return null;
    }

    // ==================== 暂存媒体（供 Tool 调用） ====================

    /**
     * 暂存原始图片或语音字节，供 Tool 调用时读取。
     *
     * @param userId     用户 ID
     * @param imageBytes 图片字节；{@code null} 时不更新
     * @param voiceBytes 语音字节；{@code null} 时不更新
     */
    /** ChatHandler → 此方法：暂存图片/语音字节供 Tool 取用 */
    public void savePendingMedia(String userId, byte[] imageBytes, byte[] voiceBytes) {
        if (imageBytes != null) pendingImageData.put(userId, imageBytes);
        if (voiceBytes != null) pendingVoiceData.put(userId, voiceBytes);
    }

    /**
     * 获取暂存的图片字节。
     *
     * @param userId 用户 ID
     * @return 图片字节；无暂存时返回 {@code null}
     */
    public byte[] getPendingImageBytes(String userId) { return pendingImageData.get(userId); }

    /**
     * 获取暂存的语音字节。
     *
     * @param userId 用户 ID
     * @return 语音字节；无暂存时返回 {@code null}
     */
    public byte[] getPendingVoiceBytes(String userId) { return pendingVoiceData.get(userId); }

    /**
     * 清除暂存的图片与语音字节。
     *
     * @param userId 用户 ID
     */
    public void clearPendingMedia(String userId) {
        pendingImageData.remove(userId);
        pendingVoiceData.remove(userId);
    }

    /**
     * 仅清除暂存的语音字节。
     *
     * @param userId 用户 ID
     */
    public void clearPendingVoice(String userId) {
        pendingVoiceData.remove(userId);
    }

    /**
     * 定时清理过期的会话与图片暂存。
     */
    @Scheduled(fixedDelayString = "${agent.memory.cleanup-interval:PT10M}")
    public synchronized void cleanupExpired() {
        long now = clock.millis();
        removeExpiredConversations(now);
        removeExpiredPendingImages(now);
    }

    private void removeExpiredConversations(long now) {
        store.entrySet().removeIf(e -> isExpired(e.getValue().lastAccessMillis(), now));
    }

    private void removeExpiredPendingImages(long now) {
        pendingImages.entrySet().removeIf(entry -> {
            List<PendingImage> list = entry.getValue();
            synchronized (list) {
                list.removeIf(p -> isExpired(p.createdAtMillis(), now));
                return list.isEmpty();
            }
        });
    }

    private boolean isExpired(long timestamp, long now) { return now - timestamp >= memoryTtl.toMillis(); }
    private void removeOldestConversation() {
        store.entrySet().stream().min(Comparator.comparingLong(e -> e.getValue().lastAccessMillis()))
                .map(Map.Entry::getKey).ifPresent(store::remove);
    }

    private record Message(String role, String content) {}
    private record Conversation(List<Message> messages, long lastAccessMillis) {
        Conversation touch(long now) { return new Conversation(messages, now); }
    }

    /**
     * 暂存图片记录，含视觉描述与超时发送所需的客户端引用。
     *
     * @param id               唯一标识
     * @param sequence         到达顺序编号（从 1 起）
     * @param visualDesc       视觉模型生成的描述
     * @param client           iLink 客户端
     * @param createdAtMillis  创建时间戳（毫秒）
     */
    public record PendingImage(
            UUID id, int sequence, String visualDesc, ILinkClient client, long createdAtMillis) {}
}
