package com.example.demo.desktop;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DesktopBindServiceTest {

    @Test
    void createSession_thenConfirm_returnsToken() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        assertTrue(svc.confirm(session.ticket(), "wx-user-1"));
        var st = svc.status(session.ticket());
        assertEquals(BindStatus.CONFIRMED, st.status());
        assertNotNull(st.desktopToken());
        assertEquals(Optional.of("wx-user-1"), svc.resolveToken(st.desktopToken()));
    }

    @Test
    void createSession_ticketIsUrlSafeAndBindPageUrlCorrect() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        assertTrue(session.ticket().length() >= 8);
        assertTrue(session.ticket().matches("[A-Za-z0-9_-]+"));
        assertEquals(
                "http://192.168.1.10:8080/api/desktop/bind/page?ticket=" + session.ticket(),
                session.bindPageUrl());
        assertNotNull(session.expiresAt());
    }

    @Test
    void status_unknownTicket_returnsUnknown() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var st = svc.status("nonexistent-ticket");
        assertEquals(BindStatus.UNKNOWN, st.status());
        assertNull(st.desktopToken());
    }

    @Test
    void confirm_expiredTicket_returnsFalse() {
        BindTicketStore store = new BindTicketStore(Duration.ofMillis(1));
        DesktopBindService svc = new DesktopBindService(
                store, new DesktopAuthStore(), "http://192.168.1.10:8080");
        var session = svc.createSession();
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertFalse(svc.confirm(session.ticket(), "wx-user-1"));
        assertEquals(BindStatus.EXPIRED, svc.status(session.ticket()).status());
    }

    @Test
    void status_confirmed_masksWechatUserId() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        svc.confirm(session.ticket(), "abcdefghijklmnop");
        var st = svc.status(session.ticket());
        assertEquals("abcd***mnop", st.wechatUserIdMasked());
    }

    @Test
    void revoke_removesToken() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        svc.confirm(session.ticket(), "wx-user-1");
        String token = svc.status(session.ticket()).desktopToken();
        svc.revoke(token);
        assertEquals(Optional.empty(), svc.resolveToken(token));
    }

    @Test
    void confirm_twice_returnsFalse() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        assertTrue(svc.confirm(session.ticket(), "wx-user-1"));
        assertFalse(svc.confirm(session.ticket(), "wx-user-2"));
    }

    @Test
    void status_confirmed_returnsSameTokenOnRepeat() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        svc.confirm(session.ticket(), "wx-user-1");
        String token1 = svc.status(session.ticket()).desktopToken();
        String token2 = svc.status(session.ticket()).desktopToken();
        assertEquals(token1, token2);
    }

    @Test
    void bindPageUrl_validTicket_returnsUrl() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        assertEquals(
                Optional.of("http://192.168.1.10:8080/api/desktop/bind/page?ticket=" + session.ticket()),
                svc.bindPageUrl(session.ticket()));
    }

    @Test
    void bindPageUrl_unknownTicket_returnsEmpty() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        assertEquals(Optional.empty(), svc.bindPageUrl("missing"));
    }

    @Test
    void desktopToken_isAtLeast64HexChars() {
        DesktopBindService svc = new DesktopBindService(
                new BindTicketStore(Duration.ofMinutes(10)),
                new DesktopAuthStore(),
                "http://192.168.1.10:8080");
        var session = svc.createSession();
        svc.confirm(session.ticket(), "wx-user-1");
        String token = svc.status(session.ticket()).desktopToken();
        assertTrue(token.length() >= 64);
        assertTrue(token.matches("[0-9a-f]+"));
    }
}
