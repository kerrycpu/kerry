package com.example.demo.agent.memory;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.example.demo.service.speech.voice.VoiceProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话与媒体暂存门面：委托给各专用 Store，对外 API 保持不变。
 *
 * <p>职责划分：</p>
 * <ul>
 *   <li>{@link ConversationStore} — 对话历史</li>
 *   <li>{@link PendingImageStore} — 纯图视觉描述暂存</li>
 *   <li>{@link PendingVoiceStore} — 语音字节暂存（供 ASR Tool）</li>
 *   <li>{@link PendingFileStore} — 用户上传文件暂存（供 file_read Tool）</li>
 *   <li>{@link VoiceReplyOptionsStore} — TTS 回复标记</li>
 *   <li>{@link OutboundImageStore} — 待发送图片字节 fallback 暂存</li>
 *   <li>{@link OutboundFileStore} — file_write 待发送文件暂存</li>
 *   <li>{@link ReplyClientStore} — 本轮消息 iLink 客户端（异步生图发送）</li>
 *   <li>{@link DeferredReplyStore} — 异步 outbound 期间延迟的文字回复</li>
 * </ul>
 */
@Component
public class ContextMemory {

    private final ConversationStore conversations;
    private final PendingImageStore pendingImages;
    private final PendingVoiceStore pendingVoice;
    private final PendingFileStore pendingFiles;
    private final VoiceReplyOptionsStore voiceReplyOptions;
    private final OutboundImageStore outboundImages;
    private final OutboundFileStore outboundFiles;
    private final ReplyClientStore replyClients;
    private final DeferredReplyStore deferredReplies;
    private final Set<String> outboundInFlight = ConcurrentHashMap.newKeySet();

    /**
     * 构造会话内存门面并初始化各 Store。
     *
     * @param clock       系统时钟
     * @param memoryTtl   会话与暂存数据的过期时长
     * @param maxUsers    最大缓存用户数
     * @param conversationRepository 对话持久化（H2 / Redis 等；测试可为 null）
     */
    @Autowired
    public ContextMemory(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration memoryTtl,
            @Value("${agent.memory.max-users:1000}") int maxUsers,
            @Value("${agent.memory.storage-rounds:100}") int storageRounds,
            @Value("${agent.memory.prompt-rounds:10}") int promptRounds,
            ConversationRepository conversationRepository) {
        this.conversations = new ConversationStore(
                clock, memoryTtl, maxUsers, storageRounds, promptRounds, conversationRepository);
        this.pendingImages = new PendingImageStore(clock, memoryTtl);
        this.pendingVoice = new PendingVoiceStore(clock, memoryTtl);
        this.pendingFiles = new PendingFileStore(clock, memoryTtl);
        this.voiceReplyOptions = new VoiceReplyOptionsStore(clock, memoryTtl);
        this.outboundImages = new OutboundImageStore(clock, memoryTtl);
        this.outboundFiles = new OutboundFileStore(clock, memoryTtl);
        this.replyClients = new ReplyClientStore();
        this.deferredReplies = new DeferredReplyStore();
    }

    /**
     * 单元测试用：不接入 H2。
     */
    public ContextMemory(Clock clock, Duration memoryTtl, int maxUsers) {
        this.conversations = new ConversationStore(clock, memoryTtl, maxUsers);
        this.pendingImages = new PendingImageStore(clock, memoryTtl);
        this.pendingVoice = new PendingVoiceStore(clock, memoryTtl);
        this.pendingFiles = new PendingFileStore(clock, memoryTtl);
        this.voiceReplyOptions = new VoiceReplyOptionsStore(clock, memoryTtl);
        this.outboundImages = new OutboundImageStore(clock, memoryTtl);
        this.outboundFiles = new OutboundFileStore(clock, memoryTtl);
        this.replyClients = new ReplyClientStore();
        this.deferredReplies = new DeferredReplyStore();
    }

    /**
     * 追加一轮 user/assistant 对话到历史。
     *
     * @param userId       用户 ID
     * @param userMsg      用户消息文本
     * @param assistantMsg 助手回复文本
     */
    public void append(String userId, String userMsg, String assistantMsg) {
        conversations.append(userId, userMsg, assistantMsg);
    }

    /**
     * 构建格式化的对话历史字符串，供 LLM prompt 使用。
     *
     * @param userId 用户 ID
     * @return 对话历史文本；无历史或已过期时返回空字符串
     */
    public String buildHistory(String userId) {
        return conversations.buildHistory(userId);
    }

    /**
     * 取上一轮助手回复文字（用于 voice repeat 朗读）。
     *
     * @param userId 用户 ID
     * @return 最近一条 assistant 消息；无历史时返回空字符串
     */
    public String getLastAssistantReply(String userId) {
        return conversations.getLastAssistantReply(userId);
    }

    /**
     * 标记本轮 LLM 回复完成后需 TTS。
     *
     * @param userId  用户 ID
     * @param options TTS 选项；{@code null} 时不写入
     */
    public void setVoiceReplyOptions(String userId, VoiceReplyOptions options) {
        voiceReplyOptions.set(userId, options);
    }

    /**
     * 取出并清除本轮 TTS 选项。
     *
     * @param userId 用户 ID
     * @return 已设置的 TTS 选项；未设置时返回 {@code null}
     */
    public VoiceReplyOptions takeVoiceReplyOptions(String userId) {
        return voiceReplyOptions.take(userId);
    }

    /**
     * 追加一张图片的视觉描述（不覆盖已有暂存）。
     *
     * @param userId     用户 ID
     * @param visualDesc 视觉模型生成的图片描述
     * @return 新创建的暂存图片记录
     */
    public PendingImage savePendingImage(String userId, String visualDesc) {
        return pendingImages.save(userId, visualDesc);
    }

    /**
     * 统计用户当前暂存的图片数量。
     *
     * @param userId 用户 ID
     * @return 暂存图片数量
     */
    public int countPendingImages(String userId) {
        return pendingImages.count(userId);
    }

    /**
     * 取出全部暂存图片并清空。
     *
     * @param userId 用户 ID
     * @return 暂存图片列表；无暂存时返回空列表
     */
    public List<PendingImage> takeAllPendingImages(String userId) {
        return pendingImages.takeAll(userId);
    }

    /**
     * 按 UUID 取出指定图片（超时任务 / 防误消费）。
     *
     * @param userId     用户 ID
     * @param expectedId 期望的图片 ID
     * @return 匹配的图片记录；不存在或已被消费时返回 {@code null}
     */
    public PendingImage takePendingImage(String userId, UUID expectedId) {
        return pendingImages.takeById(userId, expectedId);
    }

    /**
     * 暂存原始语音字节及编码参数，供 ASR Tool 读取。
     *
     * @param userId      用户 ID
     * @param voiceBytes  语音字节
     * @param encodeType  微信编码：0=AMR, 1=SILK, 2=PCM
     * @param sampleRate  采样率（Hz）
     */
    public void savePendingVoice(String userId, byte[] voiceBytes, int encodeType, int sampleRate) {
        pendingVoice.savePendingVoice(userId, voiceBytes, encodeType, sampleRate);
    }

    /**
     * 获取暂存的语音及编码参数。
     *
     * @param userId 用户 ID
     * @return 语音数据；无暂存时返回 {@code null}
     */
    public PendingVoiceData getPendingVoice(String userId) {
        return pendingVoice.getPendingVoice(userId);
    }

    /**
     * 仅清除暂存的语音字节。
     *
     * @param userId 用户 ID
     */
    public void clearPendingVoice(String userId) {
        pendingVoice.clearPendingVoice(userId);
    }

    // ==================== 文件暂存 ====================

    public void savePendingFile(String userId, byte[] fileBytes, String fileName) {
        pendingFiles.save(userId, fileBytes, fileName);
    }

    public byte[] getPendingFileBytes(String userId) {
        return pendingFiles.getBytes(userId);
    }

    public String getPendingFileName(String userId) {
        return pendingFiles.getFileName(userId);
    }

    public boolean hasPendingFile(String userId) {
        return pendingFiles.has(userId);
    }

    /**
     * 清除用户暂存的上传文件（本轮消费完成或主动丢弃）。
     *
     * @param userId 用户 ID
     */
    public void clearPendingFile(String userId) {
        pendingFiles.clear(userId);
    }

    /**
     * 绑定本轮消息处理的 iLink 客户端，供异步生图发送使用。
     *
     * @param userId 用户 ID
     * @param client iLink 客户端
     */
    public void bindReplyClient(String userId, ILinkClient client) {
        replyClients.bind(userId, client);
    }

    /**
     * 获取本轮绑定的 iLink 客户端。
     *
     * @param userId 用户 ID
     * @return 客户端；未绑定时返回 null
     */
    public ILinkClient getReplyClient(String userId) {
        return replyClients.get(userId);
    }

    /**
     * 解除本轮 iLink 客户端绑定。
     *
     * @param userId 用户 ID
     */
    public void unbindReplyClient(String userId) {
        replyClients.unbind(userId);
    }

    /**
     * 暂存待发送图片字节（生图/搜图异步 fallback）。
     *
     * @param userId 用户 ID
     * @param images 图片字节列表
     */
    public void saveOutboundImages(String userId, List<byte[]> images) {
        outboundImages.save(userId, images);
    }

    /**
     * 取出并清除暂存的待发送图片。
     *
     * @param userId 用户 ID
     * @return 图片字节列表；无暂存时返回 null
     */
    public List<byte[]> takeOutboundImages(String userId) {
        return outboundImages.take(userId);
    }

    // ==================== 文件外发（file_write Tool） ====================

    public void saveOutboundFile(String userId, byte[] fileBytes, String fileName) {
        outboundFiles.save(userId, fileBytes, fileName);
    }

    public OutboundFile takeOutboundFile(String userId) {
        return outboundFiles.take(userId);
    }

    public record OutboundFile(byte[] bytes, String fileName) {}

    /**
     * 标记用户有异步图片 outbound 任务进行中。
     *
     * @param userId 用户 ID
     */
    public void markOutboundInFlight(String userId) {
        if (userId != null) {
            outboundInFlight.add(userId);
        }
    }

    /**
     * 清除异步 outbound 进行中标记。
     *
     * @param userId 用户 ID
     */
    public void clearOutboundInFlight(String userId) {
        if (userId != null) {
            outboundInFlight.remove(userId);
        }
    }

    /**
     * @param userId 用户 ID
     * @return 是否有进行中的异步 outbound
     */
    public boolean isOutboundInFlight(String userId) {
        return userId != null && outboundInFlight.contains(userId);
    }

    /**
     * 暂存 LLM 文字回复，待图片发送后再发出。
     *
     * @param userId        用户 ID
     * @param text          回复正文
     * @param preferVoice   是否优先 TTS
     * @param voiceOverride 临时音色
     */
    public void deferReply(String userId, String text, boolean preferVoice,
                           Optional<VoiceProfile> voiceOverride) {
        deferredReplies.defer(userId, new DeferredReply(text, preferVoice, voiceOverride));
    }

    /**
     * 取出并清除暂存的延迟文字回复。
     *
     * @param userId 用户 ID
     * @return 暂存回复；无则 null
     */
    public DeferredReply takeDeferredReply(String userId) {
        return deferredReplies.take(userId);
    }

    /**
     * 定时清理过期的会话、图片暂存、语音字节、生图字节及 TTS 标记。
     */
    @Scheduled(fixedDelayString = "${agent.memory.cleanup-interval:PT10M}")
    public void cleanupExpired() {
        conversations.cleanupExpired();
        pendingImages.cleanupExpired();
        pendingVoice.cleanupExpired();
        pendingFiles.cleanupExpired();
        voiceReplyOptions.cleanupExpired();
        outboundImages.cleanupExpired();
        outboundFiles.cleanupExpired();
    }
}
