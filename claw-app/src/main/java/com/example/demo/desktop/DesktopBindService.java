package com.example.demo.desktop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 桌面微信扫码绑定核心服务：创建 ticket、确认绑定、查询状态、颁发与吊销 desktopToken。
 *
 * <p>ticket 仍存内存（短时）；desktopToken 落盘，重启后桌面端可继续鉴权。</p>
 */
@Service
public class DesktopBindService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int TICKET_RANDOM_BYTES = 6;
    private static final int TOKEN_RANDOM_BYTES = 32;

    private final BindTicketStore ticketStore;
    private final DesktopAuthStore authStore;
    private final String publicBaseUrl;
    private final Clock clock;

    /**
     * Spring 容器构造：按配置创建 Store。
     *
     * <p>类上存在多个构造器时须标注 {@link Autowired}，否则容器会误走无参实例化。</p>
     *
     * @param publicBaseUrl 手机可访问的后端根地址（用于拼 bindPageUrl）
     * @param ticketTtl     ticket 有效时长
     * @param authStoreFile token 落盘路径
     */
    @Autowired
    public DesktopBindService(
            @Value("${desktop.bind.public-base-url:http://127.0.0.1:8080}") String publicBaseUrl,
            @Value("${desktop.bind.ticket-ttl:PT10M}") Duration ticketTtl,
            @Value("${desktop.bind.auth-store-file:${user.dir}/data/desktop-auth/tokens.json}") String authStoreFile) {
        this(new BindTicketStore(ticketTtl), new DesktopAuthStore(Path.of(authStoreFile)), publicBaseUrl);
    }

    /**
     * 测试或自定义 Store 注入用构造。
     *
     * @param ticketStore   ticket 存储
     * @param authStore     token 存储
     * @param publicBaseUrl 手机可访问的后端根地址
     */
    DesktopBindService(BindTicketStore ticketStore, DesktopAuthStore authStore, String publicBaseUrl) {
        this(ticketStore, authStore, publicBaseUrl, Clock.systemUTC());
    }

    DesktopBindService(
            BindTicketStore ticketStore,
            DesktopAuthStore authStore,
            String publicBaseUrl,
            Clock clock) {
        this.ticketStore = ticketStore;
        this.authStore = authStore;
        this.publicBaseUrl = normalizeBaseUrl(publicBaseUrl);
        this.clock = clock;
    }

    /**
     * 创建新的绑定会话，生成 ticket 与 H5 说明页 URL。
     *
     * @return 绑定会话信息
     */
    public BindSession createSession() {
        String ticket = generateTicket();
        Instant expiresAt = clock.instant().plus(ticketStore.ticketTtl());
        ticketStore.put(ticket, expiresAt);
        String bindPageUrl = publicBaseUrl + "/api/desktop/bind/page?ticket=" + ticket;
        return new BindSession(ticket, bindPageUrl, expiresAt);
    }

    /**
     * 确认绑定：将 ticket 与微信用户 ID 关联，并颁发 desktopToken。
     *
     * @param ticket       绑定码
     * @param wechatUserId iLink from_user_id
     * @return 成功 true；ticket 无效、过期或已确认时 false
     */
    public boolean confirm(String ticket, String wechatUserId) {
        String desktopToken = generateDesktopToken();
        if (!ticketStore.confirm(ticket, wechatUserId, desktopToken)) {
            return false;
        }
        authStore.put(desktopToken, wechatUserId);
        return true;
    }

    /**
     * 解析 ticket 对应的 H5 说明页 URL。
     *
     * @param ticket 绑定码
     * @return 完整 URL；ticket 不存在或已过期时 empty
     */
    public Optional<String> bindPageUrl(String ticket) {
        if (!isTicketActive(ticket)) {
            return Optional.empty();
        }
        return Optional.of(publicBaseUrl + "/api/desktop/bind/page?ticket=" + ticket);
    }

    /**
     * 解析 ticket 对应的 ClawBot 绑定口令（二维码内容，不依赖手机打开局域网网页）。
     *
     * @param ticket 绑定码
     * @return 如「绑定 abc12345」；ticket 无效或过期时 empty
     */
    public Optional<String> bindCommand(String ticket) {
        if (!isTicketActive(ticket)) {
            return Optional.empty();
        }
        return Optional.of("绑定 " + ticket.trim());
    }

    /**
     * ticket 是否仍可绑定（存在且未过期）。
     *
     * @param ticket 绑定码
     * @return 可用时 true
     */
    private boolean isTicketActive(String ticket) {
        Optional<BindTicketStore.TicketEntry> entryOpt = ticketStore.get(ticket);
        if (entryOpt.isEmpty()) {
            return false;
        }
        return !ticketStore.isExpired(entryOpt.get());
    }

    /**
     * 查询 ticket 当前绑定状态。
     *
     * @param ticket 绑定码
     * @return 状态视图；未知 ticket 时 status 为 {@link BindStatus#UNKNOWN}
     */
    public BindStatusView status(String ticket) {
        Optional<BindTicketStore.TicketEntry> entryOpt = ticketStore.get(ticket);
        if (entryOpt.isEmpty()) {
            return new BindStatusView(BindStatus.UNKNOWN, null, null);
        }
        BindTicketStore.TicketEntry entry = entryOpt.get();
        if (ticketStore.isExpired(entry)) {
            return new BindStatusView(BindStatus.EXPIRED, null, null);
        }
        if (entry.confirmed()) {
            return new BindStatusView(
                    BindStatus.CONFIRMED,
                    entry.desktopToken(),
                    maskWechatUserId(entry.wechatUserId()));
        }
        return new BindStatusView(BindStatus.PENDING, null, null);
    }

    /**
     * 根据 desktopToken 解析绑定的微信用户 ID。
     *
     * @param desktopToken 长期凭证
     * @return 用户 ID；无效或已吊销时 empty
     */
    public Optional<String> resolveToken(String desktopToken) {
        return authStore.resolve(desktopToken);
    }

    /**
     * 吊销 desktopToken，退出绑定时调用。
     *
     * @param desktopToken 长期凭证
     */
    public void revoke(String desktopToken) {
        authStore.revoke(desktopToken);
    }

    /**
     * 打码微信用户 ID，供前端展示。
     *
     * @param wechatUserId 原始用户 ID
     * @return 打码后的字符串
     */
    public static String maskWechatUserId(String wechatUserId) {
        if (wechatUserId == null || wechatUserId.isBlank()) {
            return "";
        }
        if (wechatUserId.length() <= 8) {
            int prefixLen = Math.min(4, wechatUserId.length());
            return wechatUserId.substring(0, prefixLen) + "***";
        }
        return wechatUserId.substring(0, 4) + "***" + wechatUserId.substring(wechatUserId.length() - 4);
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "http://127.0.0.1:8080";
        }
        String trimmed = baseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String generateTicket() {
        byte[] bytes = new byte[TICKET_RANDOM_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String generateDesktopToken() {
        byte[] bytes = new byte[TOKEN_RANDOM_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
