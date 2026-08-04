package com.example.demo.desktop;

/**
 * 桌面微信绑定 ticket 的当前状态。
 */
public enum BindStatus {
    /** 已创建，等待用户在 ClawBot 发送绑定口令。 */
    PENDING,
    /** 已绑定成功，可颁发 desktopToken。 */
    CONFIRMED,
    /** ticket 已超过 TTL。 */
    EXPIRED,
    /** ticket 不存在或无法识别。 */
    UNKNOWN
}
