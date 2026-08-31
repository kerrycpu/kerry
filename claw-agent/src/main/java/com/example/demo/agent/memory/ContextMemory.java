package com.example.demo.agent.memory;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.example.demo.agent.memory.pending.DeferredReply;
import com.example.demo.agent.memory.pending.DeferredReplyStore;
import com.example.demo.agent.memory.pending.OutboundFileStore;
import com.example.demo.agent.memory.pending.OutboundImageStore;
import com.example.demo.agent.memory.pending.PendingFileStore;
import com.example.demo.agent.memory.pending.PendingResumeDraftStore;
import com.example.demo.agent.memory.pending.PendingResumePhotoStore;
import com.example.demo.agent.memory.pending.PendingImage;
import com.example.demo.agent.memory.pending.PendingImageStore;
import com.example.demo.agent.memory.pending.PendingOutboundFile;
import com.example.demo.agent.memory.pending.PendingVoiceData;
import com.example.demo.agent.memory.pending.PendingVoiceStore;
import com.example.demo.agent.memory.pending.ReplyClientStore;
import com.example.demo.agent.memory.pending.VoiceReplyOptions;
import com.example.demo.agent.memory.pending.VoiceReplyOptionsStore;
import com.example.demo.agent.memory.workflow.DidiOrderRecord;
import com.example.demo.agent.memory.workflow.DidiOrderStore;
import com.example.demo.agent.memory.workflow.McDonaldsOrderRecord;
import com.example.demo.agent.memory.workflow.McDonaldsOrderStore;
import com.example.demo.agent.memory.workflow.PendingDidiLocation;
import com.example.demo.agent.memory.workflow.PendingDidiLocationStore;
import com.example.demo.agent.memory.workflow.PendingDidiRide;
import com.example.demo.agent.memory.workflow.PendingDidiRideStore;
import com.example.demo.service.speech.voice.VoiceProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 会话与媒体暂存门面：委托给各专用 Store，对外 API 保持不变。
 *
 * <p>职责划分：</p>
 * <ul>
 *   <li>{@link MemoryService} — 对话历史（短期记忆，Redis）</li>
 *   <li>{@link PendingImageStore} — 纯图视觉描述暂存</li>
 *   <li>{@link PendingVoiceStore} — 语音字节暂存（供 ASR Tool）</li>
 *   <li>{@link PendingFileStore} — 用户上传文件暂存（供 file_read Tool）</li>
 *   <li>{@link PendingResumeDraftStore} — 上一版一页简历 JSON 草稿</li>
 *   <li>{@link PendingResumePhotoStore} — 简历右上角证件照</li>
 *   <li>{@link VoiceReplyOptionsStore} — TTS 回复标记</li>
 *   <li>{@link OutboundImageStore} — 待发送图片字节 fallback 暂存</li>
 *   <li>{@link OutboundFileStore} — file_write 待发送文件暂存</li>
 *   <li>{@link ReplyClientStore} — 本轮消息 iLink 客户端（异步生图发送）</li>
 *   <li>{@link DeferredReplyStore} — 异步 outbound 期间延迟的文字回复</li>
 * </ul>
 */
@Component
public class ContextMemory {

    private final PendingImageStore pendingImages;
    private final PendingVoiceStore pendingVoice;
    private final PendingFileStore pendingFiles;
    private final PendingResumeDraftStore resumeDrafts;
    private final PendingResumePhotoStore resumePhotos;
    private final VoiceReplyOptionsStore voiceReplyOptions;
    private final OutboundImageStore outboundImages;
    private final OutboundFileStore outboundFiles;
    private final ReplyClientStore replyClients;
    private final DeferredReplyStore deferredReplies;
    private final PendingDidiRideStore pendingDidiRides;
    private final PendingDidiLocationStore pendingDidiLocations;
    private final DidiOrderStore didiOrders;
    private final McDonaldsOrderStore mcdOrders;
    private final Map<String, Integer> outboundInFlight = new HashMap<>();

    /**
     * 构造会话内存门面并初始化各 Store。
     *
     * @param clock       系统时钟
     * @param memoryTtl   会话与暂存数据的过期时长
     * @param maxUsers    最大缓存用户数
     */
    @Autowired
    public ContextMemory(
            Clock clock,
            @Value("${agent.memory.ttl:PT2H}") Duration memoryTtl,
            @Value("${agent.memory.max-users:1000}") int maxUsers) {
        this.pendingImages = new PendingImageStore(clock, memoryTtl);
        this.pendingVoice = new PendingVoiceStore(clock, memoryTtl);
        this.pendingFiles = new PendingFileStore(clock, memoryTtl);
        this.resumeDrafts = new PendingResumeDraftStore(clock, memoryTtl);
        this.resumePhotos = new PendingResumePhotoStore(clock, memoryTtl);
        this.voiceReplyOptions = new VoiceReplyOptionsStore(clock, memoryTtl);
        this.outboundImages = new OutboundImageStore(clock, memoryTtl);
        this.outboundFiles = new OutboundFileStore(clock, memoryTtl);
        this.replyClients = new ReplyClientStore();
        this.deferredReplies = new DeferredReplyStore(clock, memoryTtl);
        this.pendingDidiRides = new PendingDidiRideStore(clock, memoryTtl);
        this.pendingDidiLocations = new PendingDidiLocationStore(clock, memoryTtl);
        this.didiOrders = new DidiOrderStore(clock, memoryTtl);
        this.mcdOrders = new McDonaldsOrderStore(clock, memoryTtl);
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

    /**
     * 保存最近一次滴滴估价上下文。
     *
     * @param userId 用户 ID
     * @param ride   起终点与坐标
     */
    public void savePendingDidiRide(String userId, PendingDidiRide ride) {
        pendingDidiRides.save(userId, ride);
    }

    /**
     * 读取最近一次滴滴估价上下文。
     *
     * @param userId 用户 ID
     * @return 上下文；不存在或已过期时 empty
     */
    public Optional<PendingDidiRide> getPendingDidiRide(String userId) {
        return pendingDidiRides.get(userId);
    }

    /**
     * 清除滴滴估价暂存（记忆重置或下单完成后可选调用）。
     *
     * @param userId 用户 ID
     */
    public void clearPendingDidiRide(String userId) {
        pendingDidiRides.clear(userId);
    }

    /**
     * 保存待用户确认的上下车 POI。
     *
     * @param userId   用户 ID
     * @param location POI 与坐标
     */
    public void savePendingDidiLocation(String userId, PendingDidiLocation location) {
        pendingDidiLocations.save(userId, location);
    }

    /**
     * 读取待确认的上下车 POI。
     *
     * @param userId 用户 ID
     * @return 暂存；不存在或过期时 empty
     */
    public Optional<PendingDidiLocation> getPendingDidiLocation(String userId) {
        return pendingDidiLocations.get(userId);
    }

    /**
     * 清除待确认上下车 POI。
     *
     * @param userId 用户 ID
     */
    public void clearPendingDidiLocation(String userId) {
        pendingDidiLocations.clear(userId);
    }

    /**
     * 记录本 session 新创建的滴滴订单。
     *
     * @param userId 用户 ID
     * @param record 订单信息
     */
    public void saveDidiOrder(String userId, DidiOrderRecord record) {
        didiOrders.add(userId, record);
    }

    /**
     * 更新 session 内订单状态。
     *
     * @param userId  用户 ID
     * @param orderId 订单号
     * @param status  状态
     */
    public void updateDidiOrderStatus(String userId, String orderId, String status) {
        didiOrders.updateStatus(userId, orderId, status);
    }

    /**
     * 列出本 session 滴滴订单。
     *
     * @param userId 用户 ID
     * @return 订单列表
     */
    public List<DidiOrderRecord> listDidiOrders(String userId) {
        return didiOrders.list(userId);
    }

    /**
     * 本 session 最近一条未取消的滴滴订单。
     *
     * @param userId 用户 ID
     * @return 最近可取消订单；无则 empty
     */
    public java.util.Optional<DidiOrderRecord> latestCancellableDidiOrder(String userId) {
        List<DidiOrderRecord> list = listDidiOrders(userId);
        for (int i = list.size() - 1; i >= 0; i--) {
            DidiOrderRecord record = list.get(i);
            String status = record.status();
            if (status == null || !status.contains("已取消")) {
                return java.util.Optional.of(record);
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * 清除 session 内全部滴滴订单记录。
     *
     * @param userId 用户 ID
     */
    public void clearDidiOrders(String userId) {
        didiOrders.clear(userId);
    }

    /**
     * 记录本 session 新创建的麦当劳订单。
     *
     * @param userId 用户 ID
     * @param record 订单信息
     */
    public void saveMcDonaldsOrder(String userId, McDonaldsOrderRecord record) {
        mcdOrders.add(userId, record);
    }

    /**
     * 更新 session 内麦当劳订单状态。
     *
     * @param userId  用户 ID
     * @param orderId 订单号
     * @param status  状态
     */
    public void updateMcDonaldsOrderStatus(String userId, String orderId, String status) {
        mcdOrders.updateStatus(userId, orderId, status);
    }

    /**
     * 列出本 session 麦当劳订单。
     *
     * @param userId 用户 ID
     * @return 订单列表
     */
    public List<McDonaldsOrderRecord> listMcDonaldsOrders(String userId) {
        return mcdOrders.list(userId);
    }

    /**
     * 最近一条麦当劳订单。
     *
     * @param userId 用户 ID
     * @return 最近订单
     */
    public java.util.Optional<McDonaldsOrderRecord> latestMcDonaldsOrder(String userId) {
        return mcdOrders.latest(userId);
    }

    /**
     * 清除 session 内全部麦当劳订单记录。
     *
     * @param userId 用户 ID
     */
    public void clearMcDonaldsOrders(String userId) {
        mcdOrders.clear(userId);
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
     * 保存上一版一页简历 JSON，供后续短指令修订。
     *
     * @param userId 用户 ID
     * @param json   {@code ResumeContent} JSON
     */
    public void saveResumeDraft(String userId, String json) {
        resumeDrafts.save(userId, json);
    }

    /**
     * 读取未过期的简历草稿。
     *
     * @param userId 用户 ID
     * @return JSON；无草稿时 empty
     */
    public Optional<String> getResumeDraft(String userId) {
        return resumeDrafts.get(userId);
    }

    /**
     * 是否有未过期的简历草稿。
     *
     * @param userId 用户 ID
     * @return 有草稿时 true
     */
    public boolean hasResumeDraft(String userId) {
        return resumeDrafts.has(userId);
    }

    /**
     * 保存简历右上角证件照，覆盖旧值。
     *
     * @param userId 用户 ID
     * @param bytes  图片原始字节
     */
    public void saveResumePhoto(String userId, byte[] bytes) {
        resumePhotos.save(userId, bytes);
    }

    /**
     * 读取未过期的简历证件照。
     *
     * @param userId 用户 ID
     * @return 图片字节；无头像时 empty
     */
    public Optional<byte[]> getResumePhoto(String userId) {
        return resumePhotos.get(userId);
    }

    /**
     * 是否有未过期的简历证件照。
     *
     * @param userId 用户 ID
     * @return 有头像时 true
     */
    public boolean hasResumePhoto(String userId) {
        return resumePhotos.has(userId);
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
        PendingOutboundFile file = outboundFiles.take(userId);
        return file == null ? null : new OutboundFile(file.bytes(), file.fileName());
    }

    public record OutboundFile(byte[] bytes, String fileName) {}

    /**
     * 标记用户有异步图片 outbound 任务进行中。
     *
     * @param userId 用户 ID
     */
    public synchronized void markOutboundInFlight(String userId) {
        if (userId != null) {
            outboundInFlight.merge(userId, 1, Integer::sum);
        }
    }

    /**
     * 清除异步 outbound 进行中标记。
     *
     * @param userId 用户 ID
     */
    public synchronized void clearOutboundInFlight(String userId) {
        if (userId != null) {
            outboundInFlight.remove(userId);
        }
    }

    /**
     * @param userId 用户 ID
     * @return 是否有进行中的异步 outbound
     */
    public synchronized boolean isOutboundInFlight(String userId) {
        return userId != null && outboundInFlight.containsKey(userId);
    }

    /**
     * Atomically defer a reply only while outbound media remains in progress.
     *
     * @return {@code true} when the reply was deferred; {@code false} when it
     * should be sent immediately because outbound delivery has already finished
     */
    public synchronized boolean deferReplyIfOutboundInFlight(
            String userId, String text, boolean preferVoice, Optional<VoiceProfile> voiceOverride) {
        if (!isOutboundInFlight(userId)) {
            return false;
        }
        deferredReplies.defer(userId, new DeferredReply(text, preferVoice, voiceOverride));
        return true;
    }

    /**
     * Atomically finish one outbound delivery and consume deferred replies when
     * the user's final outbound task has completed.
     */
    public synchronized List<DeferredReply> completeOutboundAndTakeDeferredReplies(String userId) {
        if (userId == null) {
            return List.of();
        }
        Integer inFlightCount = outboundInFlight.get(userId);
        if (inFlightCount == null) {
            return List.of();
        }
        if (inFlightCount > 1) {
            outboundInFlight.put(userId, inFlightCount - 1);
            return List.of();
        }
        outboundInFlight.remove(userId);
        return deferredReplies.takeAll(userId);
    }

    /**
     * 暂存 LLM 文字回复，待图片发送后再发出。
     *
     * @param userId        用户 ID
     * @param text          回复正文
     * @param preferVoice   是否优先 TTS
     * @param voiceOverride 临时音色
     */
    public synchronized void deferReply(String userId, String text, boolean preferVoice,
                           Optional<VoiceProfile> voiceOverride) {
        deferredReplies.defer(userId, new DeferredReply(text, preferVoice, voiceOverride));
    }

    /**
     * 取出并清除暂存的延迟文字回复。
     *
     * @param userId 用户 ID
     * @return 暂存回复；无则 null
     */
    public synchronized DeferredReply takeDeferredReply(String userId) {
        return deferredReplies.take(userId);
    }

    /**
     * 定时清理过期的会话、图片暂存、语音字节、生图字节及 TTS 标记。
     */
    @Scheduled(fixedDelayString = "${agent.memory.cleanup-interval:PT10M}")
    public void cleanupExpired() {
        pendingImages.cleanupExpired();
        pendingVoice.cleanupExpired();
        pendingFiles.cleanupExpired();
        resumeDrafts.cleanupExpired();
        resumePhotos.cleanupExpired();
        voiceReplyOptions.cleanupExpired();
        outboundImages.cleanupExpired();
        outboundFiles.cleanupExpired();
        pendingDidiRides.cleanupExpired();
        pendingDidiLocations.cleanupExpired();
        didiOrders.cleanupExpired();
        mcdOrders.cleanupExpired();
        deferredReplies.cleanupExpired();
    }
}
