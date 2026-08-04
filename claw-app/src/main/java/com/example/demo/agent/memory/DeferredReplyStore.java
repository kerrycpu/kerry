package com.example.demo.agent.memory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 异步图片 outbound 期间暂存 LLM 文字回复，待图片发送后再发出。
 */
final class DeferredReplyStore {

    private final Map<String, DeferredReply> store = new ConcurrentHashMap<>();

    /**
     * 暂存待发送的文字回复。
     *
     * @param userId        用户 ID
     * @param text          LLM 回复正文
     * @param preferVoice   是否优先 TTS
     * @param voiceOverride 临时音色覆盖
     */
    void defer(String userId, DeferredReply reply) {
        if (userId != null && reply != null) {
            store.put(userId, reply);
        }
    }

    /**
     * 取出并清除暂存的文字回复。
     *
     * @param userId 用户 ID
     * @return 暂存回复；无则 null
     */
    DeferredReply take(String userId) {
        return userId == null ? null : store.remove(userId);
    }
}
