package com.example.demo.agent;

import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;

/**
 * 消息上下文——将消息内容和回复能力捆绑后传给 Handler。
 *
 * 消息上下文：将 SDK 消息内容与回复能力捆绑为一个对象，Handler 只和它交互，无需关心 SDK 细节。
 *
 */
@Getter
@Slf4j
public class AgentContext {

    /** 微信发送方 ID */
    private final String fromUserId;
    /** 消息文本，图片/语音消息为占位符 */
    private final String content;
    /** iLink 客户端，用于回复消息 */
    private final ILinkClient client;
    /** 图片二进制数据，无图片时为 {@code null} */
    private final byte[] imageBytes;
    /** 语音二进制数据，无语音时为 {@code null} */
    private final byte[] voiceBytes;
    /** 微信语音编码类型：0=AMR, 1=SILK, 2=PCM */
    private final int voiceEncodeType;
    /** 语音采样率（Hz） */
    private final int voiceSampleRate;

    /**
     * 构造消息上下文。
     *
     * @param fromUserId      微信发送方 ID
     * @param content         消息文本，图片/语音消息为占位符
     * @param client          iLink 客户端，用于回复消息
     * @param imageBytes      图片二进制数据，无图片时为 {@code null}
     * @param voiceBytes      语音二进制数据，无语音时为 {@code null}
     * @param voiceEncodeType 微信语音编码类型：0=AMR, 1=SILK, 2=PCM
     * @param voiceSampleRate 语音采样率（Hz）
     */
    public AgentContext(String fromUserId, String content, ILinkClient client,
                        byte[] imageBytes, byte[] voiceBytes,
                        int voiceEncodeType, int voiceSampleRate) {
        this.fromUserId = fromUserId;
        this.content = content;
        this.client = client;
        this.imageBytes = imageBytes;
        this.voiceBytes = voiceBytes;
        this.voiceEncodeType = voiceEncodeType;
        this.voiceSampleRate = voiceSampleRate;
    }

    /**
     * 判断消息是否包含图片数据。
     *
     * @return 有非空图片字节时返回 true
     */
    public boolean hasImage() {
        return imageBytes != null && imageBytes.length > 0;
    }

    /**
     * 判断消息是否包含语音数据。
     *
     * @return 有非空语音字节时返回 true
     */
    public boolean hasVoice() {
        return voiceBytes != null && voiceBytes.length > 0;
    }

    /**
     * 回复文本消息。
     *
     * @param text 回复内容
     * @throws IOException 发送失败时抛出
     */
    /** Handler → 此方法 → client.sendText() 发文字给微信用户 */
    public void reply(String text) throws IOException {
        long started = System.nanoTime();
        try {
            client.sendText(fromUserId, text);
        } finally {
            log.info("LATENCY stage=wechat_reply replyMs={} textLength={}",
                    (System.nanoTime() - started) / 1_000_000,
                    text == null ? 0 : text.length());
        }
    }

}
