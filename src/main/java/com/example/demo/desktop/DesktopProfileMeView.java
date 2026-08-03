package com.example.demo.desktop;

/**
 * 桌面端当前绑定用户摘要（{@code GET /api/desktop/bind/me}）。
 *
 * @param wechatUserIdMasked 打码微信用户 ID
 * @param displayName        展示用名称（自定义或打码 ID）
 * @param hasAvatar          是否已上传自定义头像
 */
public record DesktopProfileMeView(
        String wechatUserIdMasked,
        String displayName,
        boolean hasAvatar) {
}
