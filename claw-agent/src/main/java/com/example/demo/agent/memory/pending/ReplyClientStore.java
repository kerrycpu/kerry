package com.example.demo.agent.memory.pending;

import com.github.wechat.ilink.sdk.ILinkClient;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本轮消息处理期间暂存 iLink 客户端，供异步生图完成后发送图片。
 */
public final class ReplyClientStore {

    private final Map<String, ILinkClient> clients = new ConcurrentHashMap<>();

    public void bind(String userId, ILinkClient client) {
        if (userId != null && client != null) {
            clients.put(userId, client);
        }
    }

    public ILinkClient get(String userId) {
        return userId == null ? null : clients.get(userId);
    }

    public void unbind(String userId) {
        if (userId != null) {
            clients.remove(userId);
        }
    }
}
