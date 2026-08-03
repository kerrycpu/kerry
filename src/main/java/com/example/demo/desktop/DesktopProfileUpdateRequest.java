package com.example.demo.desktop;

/**
 * 更新桌面个人资料请求体。
 *
 * @param displayName  新显示名；null 表示不改名
 * @param avatarBase64 头像 base64（可含 data URL 前缀）；null 表示不改头像
 * @param clearAvatar  为 true 时清除自定义头像
 */
public record DesktopProfileUpdateRequest(
        String displayName,
        String avatarBase64,
        Boolean clearAvatar) {
}
