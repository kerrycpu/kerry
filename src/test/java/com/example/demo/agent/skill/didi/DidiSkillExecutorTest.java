package com.example.demo.agent.skill.didi;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.DidiOrderRecord;
import com.example.demo.agent.memory.PendingDidiLocation;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.agent.IlinkReplySender;
import com.example.demo.agent.ReplySender;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DidiSkillExecutorTest {

    private DidiRideSessionStore store;
    private ToolRegistry toolRegistry;
    private ContextMemory contextMemory;
    private LlmClient llmClient;
    private ILinkClient client;
    private ReplySender sender;
    private DidiSkillExecutor executor;
    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        store = new DidiRideSessionStore(clock, java.time.Duration.ofHours(2));
        toolRegistry = mock(ToolRegistry.class);
        contextMemory = mock(ContextMemory.class);
        llmClient = mock(LlmClient.class);
        client = mock(ILinkClient.class);
        sender = IlinkReplySender.from(client);
        when(contextMemory.listDidiOrders(anyString())).thenReturn(java.util.List.of());
        executor = new DidiSkillExecutor(store, toolRegistry, contextMemory,
                mock(DidiIntentClassifier.class), llmClient, new ObjectMapper(), clock);
    }

    @Test
    void handleRouted_listOrders() throws IOException {
        RouteDecision decision = new RouteDecision(
                AgentRoute.DIDI, false, false, false,
                DidiIntent.Type.LIST_ORDERS, null, "", "", "", "");
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("list_orders")))
                .thenReturn("【本 session 滴滴订单】共 0 单");

        assertTrue(executor.handleRouted("u1", "现在滴滴有没有叫车订单", sender, decision));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("list_orders"));
    }

    @Test
    void handleRouted_estimate_waitsLocationConfirm() throws IOException {
        RouteDecision decision = new RouteDecision(
                AgentRoute.DIDI, false, false, false,
                DidiIntent.Type.ESTIMATE, null, "南京南", "中山陵", "南京", "");
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("resolve_poi")))
                .thenReturn("【滴滴上下车点确认】\n📍 上车：南京南");

        assertTrue(executor.handleRouted("u1", "滴滴从南京南到中山陵多少钱", sender, decision));

        assertEquals(DidiRideSession.State.WAITING_LOCATION_CONFIRM, store.get("u1").orElseThrow().state());
    }

    @Test
    void handleActiveSession_confirmLocation_thenEstimate() throws IOException {
        store.save("u1", sessionWaitingLocationConfirm());
        when(contextMemory.getPendingDidiLocation("u1")).thenReturn(Optional.of(
                new PendingDidiLocation(
                        "南京南", "中山陵", "南京",
                        "南京南站", "中山陵景区",
                        "32.0", "118.8", "32.1", "118.9")));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("estimate")))
                .thenReturn("【滴滴打车估价】\n快车 ¥15");

        assertTrue(executor.handleActiveSession("u1", "确认", sender));

        assertEquals(DidiRideSession.State.WAITING_CAR_TYPE, store.get("u1").orElseThrow().state());
        verify(contextMemory).clearPendingDidiLocation("u1");
    }

    @Test
    void handleActiveSession_selectCar() throws IOException {
        store.save("u1", sessionWaitingCarType());
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("create")))
                .thenReturn("【滴滴打车下单】\n订单号：O1");

        assertTrue(executor.handleActiveSession("u1", "快车", sender));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("\"car_type\":\"快车\""));
        assertEquals(DidiRideSession.State.DONE, store.get("u1").orElseThrow().state());
    }

    @Test
    void handleActiveSession_selectCar_createFailureKeepsWaiting() throws IOException {
        store.save("u1", sessionWaitingCarType());
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("create")))
                .thenReturn("错误：支付失败：请在滴滴 App 中为 MCP 授权账号开通微信或支付宝免密支付后重试");

        assertTrue(executor.handleActiveSession("u1", "特惠快车", sender));

        assertEquals(DidiRideSession.State.WAITING_CAR_TYPE, store.get("u1").orElseThrow().state());
        verify(client).sendText(eq("u1"), contains("下单未成功"));
    }

    @Test
    void cancelFlow_viaRoutedAndActiveSession() throws IOException {
        when(contextMemory.listDidiOrders("u1")).thenReturn(java.util.List.of(
                new DidiOrderRecord("sq0HXKnOp7G8RV", "南京南", "南京中山陵", "豪华车", "已下单")));
        RouteDecision cancel = new RouteDecision(
                AgentRoute.DIDI, false, false, false,
                DidiIntent.Type.CANCEL, null, "", "", "", "");
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("cancel")))
                .thenReturn("【取消订单】\n已取消");

        assertTrue(executor.handleRouted("u1", "取消叫车", sender, cancel));
        verify(client).sendText(eq("u1"), contains("sq0HXKnOp7G8RV"));

        assertTrue(executor.handleActiveSession("u1", "确认", sender));
        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("cancel"));
    }

    @Test
    void tryHandleRuleBased_cancelAfterOrderDone() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.DONE,
                "高桥云港", "西湖", "杭州", "特惠快车", "0H02ETWMAAmwkP", "",
                System.currentTimeMillis()));

        assertTrue(executor.tryHandleRuleBased("u1", "取消订单", sender));

        verify(client).sendText(eq("u1"), contains("0H02ETWMAAmwkP"));
        verifyNoInteractions(llmClient);
    }

    private static DidiRideSession sessionWaitingLocationConfirm() {
        return new DidiRideSession(
                DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "南京南", "中山陵", "南京", "", "", "",
                System.currentTimeMillis());
    }

    private static DidiRideSession sessionWaitingCarType() {
        return new DidiRideSession(
                DidiRideSession.State.WAITING_CAR_TYPE,
                "南京南", "中山陵", "南京", "", "", "",
                System.currentTimeMillis());
    }
}
