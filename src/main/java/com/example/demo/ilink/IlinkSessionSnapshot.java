package com.example.demo.ilink;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * iLink 登录会话快照，用于磁盘持久化（bot token、轮询游标、用户 contextToken）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record IlinkSessionSnapshot(
        String botToken,
        String userId,
        String botId,
        String baseUrl,
        String updatesCursor,
        List<ConversationEntry> conversations,
        long savedAtEpochMs
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ConversationEntry(String botId, String userId, String contextToken) {}
}
