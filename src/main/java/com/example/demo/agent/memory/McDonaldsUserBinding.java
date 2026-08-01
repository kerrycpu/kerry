package com.example.demo.agent.memory;

import java.time.Instant;

/**
 * 麦当劳用户绑定：手机号 + MCP Token。
 *
 * @param phone    11 位手机号
 * @param mcpToken 麦当劳 MCP Bearer Token
 * @param boundAt  绑定时间
 */
public record McDonaldsUserBinding(String phone, String mcpToken, Instant boundAt) {
}
