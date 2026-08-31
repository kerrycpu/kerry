package com.example.demo.agent.skill.didi;

import com.example.demo.agent.routing.DidiRouteIntent;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.DidiOrderRecord;
import com.example.demo.agent.memory.workflow.PendingDidiLocation;
import com.example.demo.agent.memory.workflow.PendingDidiRide;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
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
                DidiRouteIntent.LIST_ORDERS, null, "", "", "", "");
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("list_orders")))
                .thenReturn("【本 session 滴滴订单】共 0 单");

        assertTrue(executor.handleRouted("u1", "现在滴滴有没有叫车订单", sender, decision));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("list_orders"));
    }

    @Test
    void handleRouted_estimate_waitsLocationConfirm() throws IOException {
        RouteDecision decision = new RouteDecision(
                AgentRoute.DIDI, false, false, false,
                DidiRouteIntent.ESTIMATE, null, "南京南", "中山陵", "南京", "");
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
    void handleActiveSession_confirmLocation_sandboxGoesEstimateLimited() throws IOException {
        store.save("u1", sessionWaitingLocationConfirm());
        when(contextMemory.getPendingDidiLocation("u1")).thenReturn(Optional.of(
                new PendingDidiLocation(
                        "杭州东", "上海虹桥", "杭州",
                        "杭州东站", "上海虹桥火车站",
                        "30.0", "120.0", "31.0", "121.0")));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("estimate")))
                .thenReturn("【滴滴打车】行程已确认，正在估价…");

        assertTrue(executor.handleActiveSession("u1", "确认", sender));

        DidiRideSession session = store.get("u1").orElseThrow();
        assertEquals(DidiRideSession.State.ESTIMATE_LIMITED, session.state());
        assertEquals("杭州东", session.origin());
        assertEquals("上海虹桥", session.destination());
    }

    @Test
    void handleActiveSession_estimateLimited_metaKeepsRoute() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东站", "上海虹桥火车站", "杭州", "", "", "",
                System.currentTimeMillis()));

        assertTrue(executor.handleActiveSession("u1", "没有车型选择吗", sender));

        DidiRideSession session = store.get("u1").orElseThrow();
        assertEquals(DidiRideSession.State.ESTIMATE_LIMITED, session.state());
        assertEquals("杭州东站", session.origin());
        verify(client).sendText(eq("u1"), contains("杭州东站"));
        verify(client).sendText(eq("u1"), contains("快车"));
        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
    }

    @Test
    void handleActiveSession_estimateLimited_kuaiCheDoesNotAskOrigin() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东站", "上海虹桥火车站", "杭州", "", "", "",
                System.currentTimeMillis()));

        assertTrue(executor.handleActiveSession("u1", "快车", sender));

        assertEquals(DidiRideSession.State.ESTIMATE_LIMITED, store.get("u1").orElseThrow().state());
        verify(client).sendText(eq("u1"), argThat(t ->
                t.contains("杭州东站") && !t.contains("请告诉我出发地")));
        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
    }

    @Test
    void handleActiveSession_locationConfirm_correctDestReResolves() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "杭州东", "机场", "杭州", "", "", "",
                System.currentTimeMillis()));
        when(contextMemory.getPendingDidiLocation("u1")).thenReturn(Optional.of(
                new PendingDidiLocation(
                        "杭州东", "机场", "杭州",
                        "杭州东站", "途虎养车",
                        "30.0", "120.0", "30.1", "120.1")));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("resolve_poi")))
                .thenReturn("【滴滴上下车点确认】\n📍 下车：杭州萧山国际机场");

        assertTrue(executor.handleActiveSession("u1", "下车点为杭州萧山机场", sender));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("resolve_poi"));
        verify(contextMemory).clearPendingDidiLocation("u1");
        assertEquals(DidiRideSession.State.WAITING_LOCATION_CONFIRM, store.get("u1").orElseThrow().state());
        assertEquals("杭州萧山机场", store.get("u1").orElseThrow().destination());
        verify(client, never()).sendText(eq("u1"), argThat(t -> t.contains("请确认上下车点是否正确")));
    }

    @Test
    void handleActiveSession_locationConfirm_mcdOrderDoesNotReResolve() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "杭州东", "杭州西", "杭州", "", "", "",
                System.currentTimeMillis()));

        assertTrue(executor.handleActiveSession("u1", "点个麦辣鸡腿堡", sender));

        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
        assertEquals("杭州西", store.get("u1").orElseThrow().destination());
        verify(client).sendText(eq("u1"), argThat(t ->
                t.contains("请确认上下车点") && t.contains("挂起")));
    }

    @Test
    void handleActiveSession_listOrdersWhileCollectingSlots() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_ROUTE_SLOTS,
                "", "机场", "", "", "", "",
                System.currentTimeMillis()));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("list_orders")))
                .thenReturn("【本 session 滴滴订单】共 0 单");

        assertTrue(executor.handleActiveSession("u1", "帮我查滴滴订单", sender));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("list_orders"));
        verify(toolRegistry, never()).execute(eq("didi_ticket"), eq("u1"), contains("estimate"));
        verify(client).sendText(eq("u1"), contains("订单"));
    }

    @Test
    void handleActiveSession_routeSlots_shortPlaceContinues() throws IOException {
        store.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_ROUTE_SLOTS,
                "", "北京", "", "", "", "",
                System.currentTimeMillis()));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("resolve_poi")))
                .thenReturn("【滴滴上下车点确认】\n📍 上车：杭州东");
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text(
                "{\"origin\":\"\",\"destination\":\"\",\"city\":\"\"}"));

        assertTrue(executor.handleActiveSession("u1", "杭州东", sender));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("resolve_poi"));
        assertEquals(DidiRideSession.State.WAITING_LOCATION_CONFIRM, store.get("u1").orElseThrow().state());
        assertEquals("杭州东", store.get("u1").orElseThrow().origin());
    }

    @Test
    void handleActiveSession_selectCar_entersOrderConfirmWithoutCreate() throws IOException {
        store.save("u1", sessionWaitingCarType());
        when(contextMemory.getPendingDidiRide("u1")).thenReturn(Optional.of(
                new PendingDidiRide("南京南", "中山陵", "", "", "", "", "t1",
                        java.util.Map.of("快车", "1"), java.util.Map.of("快车", "66"))));

        assertTrue(executor.handleActiveSession("u1", "快车", sender));

        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
        assertEquals(DidiRideSession.State.WAITING_ORDER_CONFIRM, store.get("u1").orElseThrow().state());
        assertEquals("快车", store.get("u1").orElseThrow().carType());
        verify(client).sendText(eq("u1"), argThat(t ->
                t.contains("【滴滴打车确认】") && t.contains("车型：快车") && t.contains("估价：66")));
    }

    @Test
    void handleActiveSession_confirmOrder_creates() throws IOException {
        store.save("u1", sessionWaitingOrderConfirm("快车"));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("create")))
                .thenReturn("【滴滴打车下单】\n订单号：O1");

        assertTrue(executor.handleActiveSession("u1", "确认", sender));

        verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("\"car_type\":\"快车\""));
        assertEquals(DidiRideSession.State.DONE, store.get("u1").orElseThrow().state());
    }

    @Test
    void handleActiveSession_orderConfirm_switchCarType() throws IOException {
        store.save("u1", sessionWaitingOrderConfirm("快车"));
        when(contextMemory.getPendingDidiRide("u1")).thenReturn(Optional.of(
                new PendingDidiRide("南京南", "中山陵", "", "", "", "", "t1",
                        java.util.Map.of("快车", "1", "专车", "2"),
                        java.util.Map.of("快车", "66", "专车", "128"))));

        assertTrue(executor.handleActiveSession("u1", "专车", sender));

        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
        assertEquals(DidiRideSession.State.WAITING_ORDER_CONFIRM, store.get("u1").orElseThrow().state());
        assertEquals("专车", store.get("u1").orElseThrow().carType());
        verify(client).sendText(eq("u1"), contains("车型：专车"));
    }

    @Test
    void handleActiveSession_orderConfirm_reselectCarType() throws IOException {
        store.save("u1", sessionWaitingOrderConfirm("快车"));

        assertTrue(executor.handleActiveSession("u1", "换车型", sender));

        assertEquals(DidiRideSession.State.WAITING_CAR_TYPE, store.get("u1").orElseThrow().state());
        assertEquals("", store.get("u1").orElseThrow().carType());
        verify(toolRegistry, never()).execute(anyString(), anyString(), anyString());
    }

    @Test
    void handleActiveSession_confirmOrder_createFailureKeepsWaitingCarType() throws IOException {
        store.save("u1", sessionWaitingOrderConfirm("特惠快车"));
        when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("create")))
                .thenReturn("错误：支付失败：请在滴滴 App 中为 MCP 授权账号开通微信或支付宝免密支付后重试");

        assertTrue(executor.handleActiveSession("u1", "确认", sender));

        assertEquals(DidiRideSession.State.WAITING_CAR_TYPE, store.get("u1").orElseThrow().state());
        verify(client).sendText(eq("u1"), contains("下单未成功"));
    }

    @Test
    void waitingCarType_alsoCancel_abortsInsteadOfReprompt() throws IOException {
        store.save("u1", sessionWaitingCarType());

        assertTrue(executor.handleActiveSession("u1", "也取消", sender));

        assertEquals(DidiRideSession.State.DONE, store.get("u1").orElseThrow().state());
        verify(client).sendText(eq("u1"), contains("已取消本次打车"));
        verify(client, never()).sendText(eq("u1"), contains("请选择车型"));
    }

    @Test
    void waitingCarType_selectCarCancel_abortsInsteadOfReprompt() throws IOException {
        store.save("u1", sessionWaitingCarType());

        assertTrue(executor.handleActiveSession("u1", "选车取消", sender));

        assertEquals(DidiRideSession.State.DONE, store.get("u1").orElseThrow().state());
        verify(client).sendText(eq("u1"), contains("已取消本次打车"));
        verify(client, never()).sendText(eq("u1"), contains("请选择车型"));
    }

    @Test
    void cancelFlow_viaRoutedAndActiveSession() throws IOException {
        when(contextMemory.listDidiOrders("u1")).thenReturn(java.util.List.of(
                new DidiOrderRecord("sq0HXKnOp7G8RV", "南京南", "南京中山陵", "豪华车", "已下单")));
        RouteDecision cancel = new RouteDecision(
                AgentRoute.DIDI, false, false, false,
                DidiRouteIntent.CANCEL, null, "", "", "", "");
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

        assertTrue(executor.tryHandleRuleBased("u1", "取消滴滴订单", sender));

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

    private static DidiRideSession sessionWaitingOrderConfirm(String carType) {
        return new DidiRideSession(
                DidiRideSession.State.WAITING_ORDER_CONFIRM,
                "南京南", "中山陵", "南京", carType, "", "",
                System.currentTimeMillis());
    }
}
