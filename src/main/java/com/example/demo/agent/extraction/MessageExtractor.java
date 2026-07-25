package com.example.demo.agent.extraction;

import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * 消息提取器——从 SDK 的 {@link WeixinMessage} 中提取文字、图片、语音。
 *
 * <p>单一职责：只负责"从 SDK 消息里扒出内容"，不做分发和业务逻辑。
 * 图片和语音从微信 CDN 下载，提取失败时通过 SDK 发送通知给用户。</p>
 */
@Slf4j
@Component
public class MessageExtractor {

    /**
     * 从 SDK 消息中提取所有内容。
     *
     * @param msg    SDK 消息对象
     * @param client iLink 客户端（用于下载媒体）
     * @return 提取结果（文字/图片/语音）
     */
    /** AgentDispatcher → 此方法 → 从 SDK 消息中提取文字 + 下载图片 + 下载语音 */
    public ExtractedMessage extract(WeixinMessage msg, ILinkClient client) {
        long started = System.nanoTime();

        String text = extractText(msg);
        long afterText = elapsed(started);

        byte[] imageBytes = extractImage(msg, client);
        long afterImage = elapsed(started);

        VoiceInfo voiceInfo = extractVoiceInfo(msg, client);
        long afterVoice = elapsed(started);

        FileInfo fileInfo = extractFile(msg, client);
        long afterFile = elapsed(started);

        log.info("LATENCY stage=message_extract textMs={} imageMs={} voiceMs={} fileMs={} totalMs={}",
                afterText, afterImage - afterText, afterVoice - afterImage,
                afterFile - afterVoice, afterFile);

        return new ExtractedMessage(text, imageBytes, voiceInfo, fileInfo);
    }

    private String extractText(WeixinMessage msg) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;
        for (MessageItem item : items) {
            if (item.getText_item() != null) {
                return item.getText_item().getText();
            }
        }
        return null;
    }

    private byte[] extractImage(WeixinMessage msg, ILinkClient client) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;
        for (MessageItem item : items) {
            if (item.getImage_item() != null) {
                try {
                    return client.downloadImageFromMessageItem(item);
                } catch (Exception e) {
                    log.error("下载图片失败: {}", e.getMessage());
                    notifyDownloadFailure(msg, client, "图片下载失败，请重新发送图片");
                    return null;
                }
            }
        }
        return null;
    }

    private VoiceInfo extractVoiceInfo(WeixinMessage msg, ILinkClient client) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;
        for (MessageItem item : items) {
            if (item.getVoice_item() != null) {
                try {
                    var voiceItem = item.getVoice_item();
                    // 微信云端可能已自带识别结果
                    String preRecognized = voiceItem.getText();
                    if (preRecognized != null && !preRecognized.isBlank()) {
                        log.info("微信已识别语音: {}", preRecognized);
                        return new VoiceInfo(null, 0, 8000, preRecognized);
                    }
                    int encodeType = voiceItem.getEncode_type() != null ? voiceItem.getEncode_type() : 0;
                    int sampleRate = voiceItem.getSample_rate() != null ? voiceItem.getSample_rate() : 8000;
                    byte[] bytes = client.downloadVoiceFromMessageItem(item);
                    return new VoiceInfo(bytes, encodeType, sampleRate, null);
                } catch (Exception e) {
                    log.error("下载语音失败: {}", e.getMessage());
                    notifyDownloadFailure(msg, client, "语音下载失败，请重新发送语音或改用文字");
                    return null;
                }
            }
        }
        return null;
    }

    private void notifyDownloadFailure(WeixinMessage msg, ILinkClient client, String message) {
        try {
            client.sendText(msg.getFrom_user_id(), message);
        } catch (IOException e) {
            log.error("发送下载失败提示失败: {}", e.getMessage(), e);
        }
    }

    private long elapsed(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    /**
     * 消息提取结果。
     *
     * @param text       文本内容
     * @param imageBytes 图片字节
     * @param voiceInfo  语音信息
     */
    private FileInfo extractFile(WeixinMessage msg, ILinkClient client) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;
        for (MessageItem item : items) {
            if (item.getFile_item() != null) {
                try {
                    String fn = item.getFile_item().getFile_name();
                    byte[] bytes = client.downloadFileFromMessageItem(item);
                    return new FileInfo(bytes, fn != null ? fn : "file");
                } catch (Exception e) {
                    log.error("下载文件失败: {}", e.getMessage());
                    return null;
                }
            }
        }
        return null;
    }

    public record ExtractedMessage(String text, byte[] imageBytes, VoiceInfo voiceInfo,
                                   FileInfo fileInfo) {}
    public record FileInfo(byte[] bytes, String fileName) {}

    /**
     * 语音信息（原始字节 + 编码类型 + 采样率 + 预识别文字）。
     *
     * @param bytes              语音原始字节
     * @param encodeType         编码类型
     * @param sampleRate         采样率（Hz）
     * @param preRecognizedText  微信云端预识别文字
     */
    public record VoiceInfo(byte[] bytes, int encodeType, int sampleRate, String preRecognizedText) {}

}
