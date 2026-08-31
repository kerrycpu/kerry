package com.example.demo.agent.memory.conversation;

import java.util.List;

/**
 * 对话历史持久化接口（Redis 等实现可互换）。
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

    /**
     * 读取滚动摘要文本。
     *
     * @param userId 用户 ID
     * @return 摘要内容；无记录时返回空字符串
     */
    String getSummary(String userId);

    /**
     * 保存或更新滚动摘要，TTL 与对话历史一致。
     *
     * @param userId  用户 ID
     * @param summary 摘要正文
     */
    void saveSummary(String userId, String summary);

    /**
     * @param userId 用户 ID
     * @return 当前存储的对话消息总条数
     */
    int countMessages(String userId);

    /**
     * 清空该用户的对话历史与滚动摘要。
     *
     * @param userId 用户 ID
     */
    void clear(String userId);

    /**
     * 弹出并删除最早一条消息。
     *
     * @param userId 用户 ID
     * @return 消息 JSON；无消息时返回 null
     */
    String popOldestMessage(String userId);
}
