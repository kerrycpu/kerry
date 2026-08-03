package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.desktop.DesktopBindService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DesktopBindHandler 桌面绑定口令处理测试。
 */
class DesktopBindHandlerTest {

    private static final String VALID_TICKET = "AbCdEfGhIj";

    private DesktopBindService bindService;
    private DesktopBindHandler handler;
    private ILinkClient client;

    @BeforeEach
    void setUp() {
        bindService = mock(DesktopBindService.class);
        handler = new DesktopBindHandler(bindService);
        client = mock(ILinkClient.class);
    }

    /**
     * 「绑定 ticket」应被匹配。
     */
    @Test
    void matches_bindCommandWithTicket_returnsTrue() {
        assertTrue(handler.matches("绑定 " + VALID_TICKET));
        assertTrue(handler.matches("  绑定   " + VALID_TICKET + "  "));
    }

    /**
     * ticket 字母大小写不敏感。
     */
    @Test
    void matches_ticketCaseInsensitive_returnsTrue() {
        assertTrue(handler.matches("绑定 " + VALID_TICKET.toLowerCase()));
    }

    /**
     * 非绑定口令不应匹配。
     */
    @Test
    void matches_otherCommands_returnsFalse() {
        assertFalse(handler.matches("help"));
        assertFalse(handler.matches("绑定麦当劳"));
        assertFalse(handler.matches("绑定 short"));
        assertFalse(handler.matches(null));
        assertFalse(handler.matches("   "));
    }

    /**
     * 有效 ticket 确认成功时应回复成功话术。
     */
    @Test
    void handle_validTicket_repliesSuccess() throws Exception {
        when(bindService.confirm(VALID_TICKET, "wx-user-1")).thenReturn(true);
        handler.handle(new AgentContext("wx-user-1", "绑定 " + VALID_TICKET, client,
                null, null, 0, 8000, null, null, null));
        verify(bindService).confirm(VALID_TICKET, "wx-user-1");
        verify(client).sendText(eq("wx-user-1"), contains("绑定成功"));
    }

    /**
     * 无效 ticket 确认失败时应回复失败话术。
     */
    @Test
    void handle_invalidTicket_repliesFailure() throws Exception {
        when(bindService.confirm(anyString(), eq("wx-user-1"))).thenReturn(false);
        handler.handle(new AgentContext("wx-user-1", "绑定 invalid-ticket-xyz", client,
                null, null, 0, 8000, null, null, null));
        verify(client).sendText(eq("wx-user-1"), contains("绑定失败"));
    }

    /**
     * 已确认 ticket 再次绑定应失败。
     */
    @Test
    void handle_alreadyConfirmedTicket_repliesFailure() throws Exception {
        when(bindService.confirm(VALID_TICKET, "wx-user-2")).thenReturn(false);
        handler.handle(new AgentContext("wx-user-2", "绑定 " + VALID_TICKET, client,
                null, null, 0, 8000, null, null, null));
        verify(client).sendText(eq("wx-user-2"), contains("绑定失败"));
    }
}
