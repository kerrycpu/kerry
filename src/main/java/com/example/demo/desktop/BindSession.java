package com.example.demo.desktop;

import java.time.Instant;

/**
 * 新建绑定会话的返回值：ticket、手机扫码 URL 与过期时间。
 *
 * @param ticket       URL-safe 绑定码
 * @param bindPageUrl  手机 H5 说明页完整 URL
 * @param expiresAt    ticket 过期时刻（UTC）
 */
public record BindSession(String ticket, String bindPageUrl, Instant expiresAt) {
}
