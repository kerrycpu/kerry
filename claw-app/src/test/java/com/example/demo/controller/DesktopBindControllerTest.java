package com.example.demo.controller;

import com.example.demo.desktop.BindSession;
import com.example.demo.desktop.BindStatus;
import com.example.demo.desktop.BindStatusView;
import com.example.demo.desktop.DesktopBindService;
import com.example.demo.desktop.DesktopProfileMeView;
import com.example.demo.desktop.DesktopProfileService;
import com.example.demo.service.QrPngService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DesktopBindControllerTest {

    @Mock
    private DesktopBindService bindService;

    @Mock
    private DesktopProfileService profileService;

    @Mock
    private QrPngService qrPngService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                new DesktopBindController(bindService, profileService, qrPngService)).build();
    }

    @Test
    void createSession_returnsBindSessionJson() throws Exception {
        Instant expiresAt = Instant.parse("2026-08-02T12:00:00Z");
        when(bindService.createSession()).thenReturn(
                new BindSession("abc123", "http://192.168.1.10:8080/api/desktop/bind/page?ticket=abc123", expiresAt));

        mockMvc.perform(post("/api/desktop/bind/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket").value("abc123"))
                .andExpect(jsonPath("$.bindPageUrl").value(
                        "http://192.168.1.10:8080/api/desktop/bind/page?ticket=abc123"))
                .andExpect(jsonPath("$.expiresAt").value("2026-08-02T12:00:00Z"));
    }

    @Test
    void status_returnsBindStatusViewJson() throws Exception {
        when(bindService.status("abc123")).thenReturn(
                new BindStatusView(BindStatus.CONFIRMED, "token-hex", "abcd***mnop"));

        mockMvc.perform(get("/api/desktop/bind/status").param("ticket", "abc123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.desktopToken").value("token-hex"))
                .andExpect(jsonPath("$.wechatUserIdMasked").value("abcd***mnop"));
    }

    @Test
    void bindPage_returnsHtmlWithBindCommand() throws Exception {
        mockMvc.perform(get("/api/desktop/bind/page").param("ticket", "abc123"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("abc123")))
                .andExpect(content().string(containsString("class=\"cmd\"")));
    }

    @Test
    void bindQr_validTicket_returnsPngOfBindCommand() throws Exception {
        String command = "绑定 abc123";
        byte[] png = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47};
        when(bindService.bindCommand("abc123")).thenReturn(Optional.of(command));
        when(qrPngService.toPng(command)).thenReturn(png);

        mockMvc.perform(get("/api/desktop/bind/qr.png").param("ticket", "abc123"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(content().bytes(png));

        verify(qrPngService).toPng(eq(command));
    }

    @Test
    void bindQr_unknownTicket_returns404() throws Exception {
        when(bindService.bindCommand("missing")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/desktop/bind/qr.png").param("ticket", "missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    void me_validToken_returnsMaskedUserId() throws Exception {
        when(profileService.me("good-token")).thenReturn(Optional.of(
                new DesktopProfileMeView("abcd***mnop", "小明", true)));

        mockMvc.perform(get("/api/desktop/bind/me").header("Authorization", "Bearer good-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wechatUserIdMasked").value("abcd***mnop"))
                .andExpect(jsonPath("$.displayName").value("小明"))
                .andExpect(jsonPath("$.hasAvatar").value(true));
    }

    @Test
    void me_missingToken_returns401() throws Exception {
        mockMvc.perform(get("/api/desktop/bind/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void me_invalidToken_returns401() throws Exception {
        when(profileService.me(anyString())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/desktop/bind/me").header("Authorization", "Bearer bad-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logout_withBearer_returns204() throws Exception {
        mockMvc.perform(post("/api/desktop/bind/logout").header("Authorization", "Bearer good-token"))
                .andExpect(status().isNoContent());

        verify(bindService).revoke("good-token");
    }

    @Test
    void logout_missingBearer_returns401() throws Exception {
        mockMvc.perform(post("/api/desktop/bind/logout"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void buildBindPageHtml_containsBindCommand() {
        String html = DesktopBindController.buildBindPageHtml("test-ticket");
        assertTrue(html.contains("绑定 test-ticket"));
        assertTrue(html.contains("ClawBot"));
    }
}
