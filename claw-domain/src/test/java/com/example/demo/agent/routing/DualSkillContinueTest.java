package com.example.demo.agent.routing;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.agent.routing.contributor.DidiRouteContributor;
import com.example.demo.agent.routing.contributor.McDonaldsRouteContributor;
import com.example.demo.agent.routing.contributor.TravelRouteContributor;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.didi.DidiRideSession;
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

/**
 * 双 Skill 同时 active：语义续聊走 LLM；禁止规则把「取消」抢成滴滴选车型。
 */
class DualSkillContinueTest {

    private LlmClient llmClient;
    private DidiRideSessionStore didiSessionStore;
    private McDonaldsSessionStore mcdSessionStore;
    private AgentMessageRouter router;
    private AgentMessageRouter routerDidiFirst;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        Clock clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        didiSessionStore = new DidiRideSessionStore(clock, java.time.Duration.ofHours(2));
        mcdSessionStore = new McDonaldsSessionStore(clock, java.time.Duration.ofHours(2));
        SkillExecutor skillExecutor = mock(SkillExecutor.class);
        when(skillExecutor.getPendingSnapshot(anyString())).thenReturn(Optional.empty());
        ContextMemory contextMemory = new ContextMemory(clock, java.time.Duration.ofHours(2), 1000);
        DidiSkillExecutor didiSkillExecutor = mock(DidiSkillExecutor.class);
        McDonaldsSkillExecutor mcdSkillExecutor = mock(McDonaldsSkillExecutor.class);
        McDonaldsUserBindingStore mcdBindingStore = mock(McDonaldsUserBindingStore.class);

        McDonaldsRouteContributor mcd = new McDonaldsRouteContributor(
                mcdSessionStore, mcdSkillExecutor, mcdBindingStore, contextMemory);
        DidiRouteContributor didi = new DidiRouteContributor(
                didiSessionStore, didiSkillExecutor, contextMemory);
        TravelRouteContributor travel = new TravelRouteContributor(
                skillExecutor,
                mock(com.example.demo.agent.skill.travel.TravelTaskStore.class),
                mock(com.example.demo.agent.skill.travel.TravelCapabilityExecutor.class),
                true);

        router = new AgentMessageRouter(llmClient, new ObjectMapper(), List.of(mcd, travel, didi));
        routerDidiFirst = new AgentMessageRouter(llmClient, new ObjectMapper(), List.of(didi, mcd, travel));
    }

    @Test
    void intents_waiSong_isMcdSceneNotDidiPlace() {
        assertTrue(DidiIntent.isMcdSceneReply("外送"));
        assertFalse(DidiIntent.isLikelyPlaceReply("外送"));
        assertEquals(DidiIntent.LocationConfirmKind.OTHER, DidiIntent.classifyLocationConfirm("外送"));
        assertFalse(DidiIntent.isActiveFlowReply("外送", DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertFalse(McDonaldsIntent.isNewOrderRequest("外送", McDonaldsSession.State.WAITING_SCENE));
        assertTrue(McDonaldsIntent.isActiveFlowReply("外送", "WAITING_SCENE"));
    }

    @Test
    void route_didiParked_mcdWaitingScene_waiSongContinuesMcdViaLlm() {
        saveDualActiveLocationConfirmAndScene();
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"continue_mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "外送");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        assertFalse(decision.clearMcdSession());
        assertFalse(decision.clearDidiSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_didiFirstContributorOrder_stillContinuesMcdOnWaiSongViaLlm() {
        saveDualActiveLocationConfirmAndScene();
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"continue_mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = routerDidiFirst.route("u1", "外送");

        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        assertFalse(decision.clearMcdSession());
        verify(llmClient).call(anyString());
    }

    @Test
    void route_cancelWhileMcdOrderingAndDidiCarType_doesNotContinueDidi() {
        didiSessionStore.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_CAR_TYPE,
                "杭州东", "杭州西", "杭州", "", "", "", System.currentTimeMillis()));
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_ITEMS,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "{}", "", "", "", System.currentTimeMillis()));
        when(llmClient.call(anyString())).thenReturn(LlmResponse.text("""
                {"route":"continue_mcdonalds","clear_travel_pending":false,"clear_didi_session":false,
                "clear_mcd_session":false,"didi_intent":"none","mcd_intent":"none",
                "origin":"","destination":"","city":"","order_id":""}"""));

        RouteDecision decision = router.route("u1", "取消");

        assertNotEquals(AgentRoute.CONTINUE_DIDI, decision.route());
        assertEquals(AgentRoute.CONTINUE_MCDONALDS, decision.route());
        verify(llmClient).call(argThat(prompt ->
                prompt.contains("WAITING_ITEMS")
                        && prompt.contains("WAITING_CAR_TYPE")
                        && prompt.contains("禁止变成滴滴")));
    }

    private void saveDualActiveLocationConfirmAndScene() {
        didiSessionStore.save("u1", new DidiRideSession(
                DidiRideSession.State.WAITING_LOCATION_CONFIRM,
                "杭州东", "杭州西", "杭州", "", "", "", System.currentTimeMillis()));
        mcdSessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_SCENE,
                "ORDER", "", 1, "", "", "",
                "[]", "", "", "", System.currentTimeMillis()));
    }
}
