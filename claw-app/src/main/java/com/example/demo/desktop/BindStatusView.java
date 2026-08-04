package com.example.demo.desktop;

/**
 * 绑定 ticket 查询结果，供桌面轮询展示。
 *
 * @param status               当前状态
 * @param desktopToken         绑定成功后的长期凭证；非 CONFIRMED 时为 null
 * @param wechatUserIdMasked   打码后的微信用户 ID；非 CONFIRMED 时为 null
 */
public record BindStatusView(BindStatus status, String desktopToken, String wechatUserIdMasked) {
}
