package com.example.demo.agent;

import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.Getter;

import java.io.IOException;

/**
 * 消息上下文——把收到的消息和回复能力捆在一起，传给 handler
 */
@Getter
public class AgentContext {

    /** 谁发的 */
    private final String fromUserId;
    /** 消息正文（图片消息则为 "[图片消息]"） */
    private final String content;
    /** ilink 客户端，用于回复 */
    private final ILinkClient client;
    /** 图片二进制数据，非图片消息为 null */
    private final byte[] imageBytes;

    public AgentContext(String fromUserId, String content, ILinkClient client, byte[] imageBytes) {
        this.fromUserId = fromUserId;
        this.content = content;
        this.client = client;
        this.imageBytes = imageBytes;
    }

    /** 是否包含图片 */
    public boolean hasImage() {
        return imageBytes != null && imageBytes.length > 0;
    }

    /** 回复文本消息给发信人 */
    public void reply(String text) throws IOException {
        client.sendText(fromUserId, text);
    }

}
