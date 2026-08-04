package com.example.demo.service.reply;

import com.github.wechat.ilink.sdk.ILinkClient;

import java.io.IOException;

/**
 * 将 {@link ILinkClient} 适配为 {@link ReplySender}。
 */
public final class IlinkReplySender implements ReplySender {

    private final ILinkClient client;

    private IlinkReplySender(ILinkClient client) {
        this.client = client;
    }

    /**
     * 包装 iLink 客户端。
     *
     * @param client 真实客户端
     * @return ReplySender 适配器
     */
    public static ReplySender from(ILinkClient client) {
        return new IlinkReplySender(client);
    }

    @Override
    public void sendText(String userId, String text) throws IOException {
        client.sendText(userId, text);
    }

    @Override
    public void sendImage(String userId, byte[] data, String fileName, String caption) throws IOException {
        client.sendImage(userId, data, fileName, caption);
    }

    @Override
    public void sendFile(String userId, byte[] data, String fileName, String caption) throws IOException {
        client.sendFile(userId, data, fileName, caption);
    }

    @Override
    public boolean supportsVoiceFile() {
        return true;
    }
}
