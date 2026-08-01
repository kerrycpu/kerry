package com.example.demo.agent.routing;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.contributor.DidiRouteContributor;
import com.example.demo.agent.routing.contributor.McDonaldsRouteContributor;
import com.example.demo.agent.routing.contributor.TravelRouteContributor;
import com.example.demo.agent.skill.SkillContext;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AgentMessageRouterTest {

    private LlmClient llmClient;
    private DidiRideSessionStore didiSessionStore;
    private McDonaldsSessionStore mcdSessionStore;
    private SkillExecutor skillExecutor;
    private DidiSkillExecutor didiSkillExecutor;
    private McDonaldsSkillExecutor mcdSkillExecutor;
    private McDonaldsUserBindingStore mcdBindingStore;
    private ContextMemory contextMemory;
    private AgentMessageRouter router;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        Clock clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        didiSessionStore = new DidiRideSessionStore(clock, java.time.Duration.ofHours(2));
        mcdSessionStore = new McDonaldsSessionStore(clock, java.time.Duration.ofHours(2));
        mcdBindingStore = mock(McDonaldsUserBindingStore.class);
        when(mcdBindingStore.isBound(anyString())).thenReturn(true);
        contextMemory = new ContextMemory(clock, java.time.Duration.ofHours(2), 1000);
        skillExecutor = mock(SkillExecutor.class);
        didiSkillExecutor = mock(DidiSkillExecutor.class);
        mcdSkillExecutor = mock(McDonaldsSkillExecutor.class);

        DidiRouteContributor didiContributor = new DidiRouteContributor(didiSessionStore, didiSkillExecutor);
        TravelRouteContributor travelContributor = new TravelRouteContributor(skillExecutor);
        McDonaldsRouteContributor mcdContributor = new McDonaldsRouteContributor(
                mcdSessionStore, mcdSkillExecutor, mcdBindingStore, contextMemory);

        router = new AgentMessageRouter(llmClient, new ObjectMapper(),
                List.of(didiContributor, travelContributor, mcdContributor));
    }

    @Test
    void route_weatherWhileTravelPending_clearsTravel() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.of(
                new SkillExecutor.PendingSnapshot(
                        SkillContext.State.WAITING_SUPPLEMENT,
                        "请告诉我出发地",
                        "travel")));
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"chat","clear_travel_pending":true,"clear_didi_session":false,
                "didi_intent":"none","mcd_intent":"none","origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "今天天气怎么样");

        assertEquals(AgentRoute.CHAT, decision.route());
        assertTrue(decision.clearTravelPending());
    }

    @Test
    void route_numericDuringMcdStoreSelection_continuesWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_STORE,
                "ORDER", "", 1, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "1");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_phoneDuringMcdBind_continuesWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_BIND_PHONE,
                "BIND", "", 0, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "绑定麦当劳\n[用户追加] 13812345678");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_didiListOrders() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"didi","clear_travel_pending":false,"clear_didi_session":false,
                "didi_intent":"list_orders","mcd_intent":"none","origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "现在滴滴有没有叫车订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(com.example.demo.agent.skill.didi.DidiIntent.Type.LIST_ORDERS, decision.didiIntent());
    }

    @Test
    void route_cancelOrder_routesToMcDonaldsWhenBound() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "取消订单");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertEquals(McDonaldsIntent.Type.QUERY_ORDER, decision.mcdIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_myOrders_routesToMcDonaldsWhenBound() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "我的订单");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        assertEquals(McDonaldsIntent.Type.QUERY_ORDER, decision.mcdIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_didiCancelOrder_usesFastPathWithoutLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "取消滴滴订单");

        assertEquals(AgentRoute.DIDI, decision.route());
        assertEquals(com.example.demo.agent.skill.didi.DidiIntent.Type.CANCEL, decision.didiIntent());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_waitingLocationConfirm_usesLlmForIntent() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"continue_didi","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "确认");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_waitingCarType_continuesViaFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        didiSessionStore.save("u1", new com.example.demo.agent.skill.didi.DidiRideSession(
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_CAR_TYPE,
                "A", "B", "杭州", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "特惠快车");

        assertEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_mcdOrder_usesFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "帮我点一个麦辣鸡腿堡套餐");

        assertEquals(AgentRoute.MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_menu_usesChatFastPathWhenIdle() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "菜单");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_menuDuringMcdOrdering_continuesViaFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "{}", "", "", "", System.currentTimeMillis()));

        RouteDecision decision = router.route("u1", "菜单");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_trainTicketQuery_usesChatFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "杭州到广东 8 月 12 日高铁票");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_travelPlanning_usesTravelFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "帮我规划去广东的行程");

        assertEquals(AgentRoute.TRAVEL, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_pointToPointWithDate_usesChatFastPath() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());

        RouteDecision decision = router.route("u1", "杭州到广东 2026-08-12");

        assertEquals(AgentRoute.CHAT, decision.route());
        verifyNoInteractions(llmClient);
    }

    @Test
    void route_unrelatedTopicDuringMcdOrdering_exitsToChatViaLlm() {
        when(skillExecutor.getPendingSnapshot("u1")).thenReturn(Optional.empty());
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "{}", "", "", "", System.currentTimeMillis()));
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"chat","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":true,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "每天晚上8点汇报今日新闻");

        assertEquals(AgentRoute.CHAT, decision.route());
        assertTrue(decision.clearMcdSession());
        verify(llmClient).call(anyString());
    }
}
