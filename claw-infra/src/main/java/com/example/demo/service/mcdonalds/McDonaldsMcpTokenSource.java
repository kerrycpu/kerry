package com.example.demo.service.mcdonalds;

import java.util.Optional;

/**
 * 按微信用户解析麦当劳 MCP Bearer Token（由 Agent Memory 层实现）。
 */
public interface McDonaldsMcpTokenSource {

    /**
     * 查找用户已绑定的 MCP Token。
     *
     * @param userId 微信用户 ID
     * @return Token；未绑定则为 empty
     */
    Optional<String> findMcpToken(String userId);
}
