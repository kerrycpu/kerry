package com.example.demo.agent.memory;

import java.util.List;

/**
 * 对话历史持久化接口（H2、Redis 等实现可互换）。
 */
public interface ConversationRepository {

    /**
     * 追加一条消息。
     *
     * @param userId  用户 ID
     * @param role    user / assistant
     * @param content 消息正文
     */
    void append(String userId, String role, String content);

    /**
     * 读取最近若干轮对话（按时间正序）。
     *
     * @param userId    用户 ID
     * @param maxRounds 最多轮次（每轮 user+assistant 两条）
     * @return 消息列表；无记录时返回空列表
     */
    List<ConversationMessage> loadRecent(String userId, int maxRounds);

    /**
     * @param userId 用户 ID
     * @return 最近一条 assistant 消息；无则空字符串
     */
    String getLastAssistantReply(String userId);
}
