package com.example.demo.agent.memory;

import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 上下文记忆——按用户 ID 存储对话历史 + 暂存图片（解决微信图文分离）
 */
@Slf4j
@Component
public class ContextMemory {

    private static final int MAX_ROUNDS = 10;

    private final Map<String, List<Message>> store = new ConcurrentHashMap<>();
    private final Map<String, PendingImage> pendingImages = new ConcurrentHashMap<>();
    // 近期 OCR：pending 被超时清掉后，文字来了还能用（无图片，只有文字）
    private final Map<String, String> recentOcr = new ConcurrentHashMap<>();

    // ==================== 对话记忆 ====================

    public void append(String userId, String userMsg, String assistantMsg) {
        List<Message> history = store.computeIfAbsent(userId, k -> new ArrayList<>());
        history.add(new Message("user", userMsg));
        history.add(new Message("assistant", assistantMsg));

        int maxMessages = MAX_ROUNDS * 2;
        while (history.size() > maxMessages) {
            history.remove(0);
            history.remove(0);
        }
    }

    public String buildHistory(String userId) {
        List<Message> history = store.get(userId);
        if (history == null || history.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("对话历史：\n");
        for (Message msg : history) {
            sb.append(msg.role).append(": ").append(msg.content).append("\n");
        }
        return sb.toString();
    }

    public void clear(String userId) {
        store.remove(userId);
        pendingImages.remove(userId);
        recentOcr.remove(userId);
        log.info("清除记忆: {}", userId);
    }

    // ==================== 暂存图片 ====================

    public void savePendingImage(String userId, byte[] imageBytes, String ocrText, ILinkClient client) {
        pendingImages.put(userId, new PendingImage(imageBytes, ocrText, client));
        // 同时存 OCR 文字，pending 被超时清掉后还能用
        if (!ocrText.isBlank()) {
            recentOcr.put(userId, ocrText);
        }
        log.info(">>> [暂存] {} | OCR {} 字 | 等待文字", userId, ocrText.length());
    }

    /** 取出暂存图片，同时清掉 */
    public PendingImage takePendingImage(String userId) {
        PendingImage img = pendingImages.remove(userId);
        if (img != null) {
            log.info(">>> [取出] {} 暂存图片（含图片数据）", userId);
        }
        return img;
    }

    /** 取出近期 OCR 文字（pending 被超时清掉后用的备用数据） */
    public String takeRecentOcr(String userId) {
        String text = recentOcr.remove(userId);
        if (text != null) {
            log.info(">>> [OCR缓存] {} 取出近期 OCR | {} 字（图片已过期，仅文字可用）", userId, text.length());
        }
        return text;
    }

    private record Message(String role, String content) {}

    public record PendingImage(byte[] imageBytes, String ocrText, ILinkClient client) {}
}
