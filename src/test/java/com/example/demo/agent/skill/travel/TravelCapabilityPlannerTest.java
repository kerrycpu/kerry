package com.example.demo.agent.skill.travel;

import com.example.demo.agent.llm.LlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * TravelCapabilityPlanner 规则优先规划测试。
 */
class TravelCapabilityPlannerTest {

    private TravelCapabilityPlanner planner;

    @BeforeEach
    void setUp() {
        planner = new TravelCapabilityPlanner(mock(LlmClient.class), new ObjectMapper());
    }

    @Test
    void plan_nationalDayBeijing_showsMenu() {
        TravelPlan plan = planner.plan("国庆北京5天行程", TravelTaskContext.empty(0));

        assertTrue(plan.showMenu());
        assertEquals("北京", plan.destination());
        assertEquals("5", plan.duration());
        assertTrue(plan.date().contains("10-01"));
        assertTrue(plan.capabilities().isEmpty());
    }

    @Test
    void plan_menu3_asksOrigin() {
        TravelTaskContext ctx = TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("date", "2026-10-01", 1)
                .withSlot("pendingAsk", "menu", 1);

        TravelPlan plan = planner.plan("3", ctx);

        assertEquals(List.of(TravelCapability.TICKET), plan.capabilities());
        assertTrue(plan.askUser().contains("出发"));
        assertFalse(plan.showMenu());
    }

    @Test
    void plan_mergedAppendMenu3_asksOriginNotGuide() {
        TravelTaskContext ctx = TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("date", "2026-10-01", 1)
                .withSlot("duration", "5", 1)
                .withSlot("pendingAsk", "menu", 1);

        TravelPlan plan = planner.plan("国庆北京5天行程\n[用户追加] 3", ctx);

        assertEquals(List.of(TravelCapability.TICKET), plan.capabilities());
        assertTrue(plan.askUser().contains("出发"));
        assertFalse(plan.showMenu());
    }

    @Test
    void lastUserSegment_readsAppendOnly() {
        assertEquals("3", TravelCapabilityPlanner.lastUserSegment("国庆北京5天行程\n[用户追加] 3"));
        assertEquals("杭州", TravelCapabilityPlanner.lastUserSegment("杭州"));
    }

    @Test
    void plan_originAfterTicket_executesTicket() {
        TravelTaskContext ctx = TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("date", "2026-10-01", 1)
                .withSlot("capabilities", "ticket", 1)
                .withSlot("pendingAsk", "origin", 1);

        TravelPlan plan = planner.plan("杭州", ctx);

        assertEquals(List.of(TravelCapability.TICKET), plan.capabilities());
        assertEquals("杭州", plan.origin());
        assertTrue(plan.askUser().isBlank());
    }

    @Test
    void plan_weatherOnly() {
        TravelTaskContext ctx = TravelTaskContext.empty(1)
                .withSlot("destination", "北京", 1)
                .withSlot("capabilities", "ticket", 1);

        TravelPlan plan = planner.plan("杭州今天下雨吗", ctx);

        assertEquals(List.of(TravelCapability.WEATHER), plan.capabilities());
        assertEquals("杭州", plan.destination());
    }
}
