package com.example.demo.desktop;

/**
 * 单个微信用户的桌面资料落盘记录。
 *
 * @param displayName    显示名；可为空表示未自定义
 * @param avatarFileName 头像文件名（位于 avatars 目录）；可为空
 * @param updatedAtEpochMs 最后更新时间（毫秒）
 */
public record DesktopProfileEntry(
        String displayName,
        String avatarFileName,
        long updatedAtEpochMs) {
}
