package com.example.demo.desktop;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 绑定 ticket 生命周期存储（一期内存 {@link ConcurrentHashMap}）。
 *
 * <p>ticket 创建后待确认；确认后缓存 desktopToken 与 wechatUserId，供 status 重复查询。</p>
 */
class BindTicketStore {

    private final Map<String, TicketEntry> tickets = new ConcurrentHashMap<>();
    private final Duration ticketTtl;
    private final Clock clock;

    /**
     * @param ticketTtl ticket 有效时长
     */
    BindTicketStore(Duration ticketTtl) {
        this(ticketTtl, Clock.systemUTC());
    }

    BindTicketStore(Duration ticketTtl, Clock clock) {
        this.ticketTtl = ticketTtl;
        this.clock = clock;
    }

    /**
     * 登记新 ticket。
     *
     * @param ticket    绑定码
     * @param expiresAt 过期时刻
     */
    void put(String ticket, Instant expiresAt) {
        if (ticket == null || ticket.isBlank() || expiresAt == null) {
            return;
        }
        tickets.put(ticket, TicketEntry.pending(expiresAt));
    }

    /**
     * 读取 ticket 记录（不过滤过期，由调用方判断）。
     *
     * @param ticket 绑定码
     * @return 记录；不存在时 empty
     */
    Optional<TicketEntry> get(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tickets.get(ticket));
    }

    /**
     * 确认绑定：写入微信用户 ID 与 desktopToken，标记为已确认。
     *
     * @param ticket        绑定码
     * @param wechatUserId  iLink from_user_id
     * @param desktopToken  颁发的长期凭证
     * @return 成功 true；不存在、已过期或已确认时 false
     */
    boolean confirm(String ticket, String wechatUserId, String desktopToken) {
        if (ticket == null || ticket.isBlank() || wechatUserId == null || wechatUserId.isBlank()
                || desktopToken == null || desktopToken.isBlank()) {
            return false;
        }
        TicketEntry current = tickets.get(ticket);
        if (current == null || current.confirmed() || isExpired(current)) {
            return false;
        }
        tickets.put(ticket, current.confirm(wechatUserId, desktopToken));
        return true;
    }

    /**
     * 判断 ticket 是否已过期。
     *
     * @param entry ticket 记录
     * @return 已过期 true
     */
    boolean isExpired(TicketEntry entry) {
        return entry == null || !clock.instant().isBefore(entry.expiresAt());
    }

    Duration ticketTtl() {
        return ticketTtl;
    }

    /**
     * 单条 ticket 记录。
     *
     * @param expiresAt     过期时刻
     * @param wechatUserId  确认后的微信用户 ID；未确认时为 null
     * @param desktopToken  确认后颁发的 token；未确认时为 null
     * @param confirmed     是否已确认
     */
    record TicketEntry(Instant expiresAt, String wechatUserId, String desktopToken, boolean confirmed) {

        static TicketEntry pending(Instant expiresAt) {
            return new TicketEntry(expiresAt, null, null, false);
        }

        TicketEntry confirm(String wechatUserId, String desktopToken) {
            return new TicketEntry(expiresAt, wechatUserId, desktopToken, true);
        }
    }
}
