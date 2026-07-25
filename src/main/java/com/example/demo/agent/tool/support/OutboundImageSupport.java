package com.example.demo.agent.tool.support;

import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.List;

/**
 * 生图/搜图 Tool 共用的微信图片发送辅助。
 *
 * <p>供 {@code ImageGenTool}、{@code ImageSearchTool} 异步 outbound 完成后直发图片。</p>
 */
@Slf4j
public final class OutboundImageSupport {

    private OutboundImageSupport() {}

    /**
     * 逐张发送图片到微信。
     *
     * @param client         iLink 客户端
     * @param userId         用户 ID
     * @param images         PNG 字节列表
     * @param filenamePrefix 文件名前缀
     * @param logTag         日志标签
     */
    public static void sendImages(ILinkClient client, String userId, List<byte[]> images,
                                  String filenamePrefix, String logTag) {
        if (client == null || images == null) {
            return;
        }
        for (int i = 0; i < images.size(); i++) {
            try {
                String filename = images.size() == 1
                        ? filenamePrefix + ".png"
                        : filenamePrefix + "-" + (i + 1) + ".png";
                client.sendImage(userId, images.get(i), filename, "");
                log.info("├─ [{}] {}KB file={}", logTag, images.get(i).length / 1024, filename);
            } catch (IOException e) {
                log.error("发送图片失败: {}", e.getMessage());
            }
        }
    }

    /**
     * 发送纯文字通知（如异步失败提示）。
     *
     * @param client  iLink 客户端
     * @param userId  用户 ID
     * @param message 通知内容
     */
    public static void notifyText(ILinkClient client, String userId, String message) {
        if (client == null || message == null) {
            return;
        }
        try {
            client.sendText(userId, message);
        } catch (IOException e) {
            log.error("发送错误提示失败: {}", e.getMessage());
        }
    }
}
