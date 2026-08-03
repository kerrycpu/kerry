package com.example.demo.agent.routing;

import com.example.demo.agent.skill.didi.DidiIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsIntent;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import com.example.demo.agent.skill.travel.TravelIntent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkillNewFlowSignalsTest {

    @Test
    void explicitRestart_phrases() {
        assertTrue(SkillNewFlowSignals.explicitRestart("重新打车"));
        assertTrue(SkillNewFlowSignals.explicitRestart("换一单"));
        assertFalse(SkillNewFlowSignals.explicitRestart("确认"));
        assertFalse(SkillNewFlowSignals.explicitRestart("快车"));
    }

    @Test
    void didiNewRide_vsContinue() {
        assertTrue(DidiIntent.isNewRideRequest("帮我叫个车去机场"));
        assertTrue(DidiIntent.isNewRideRequest("重新打车，西湖到城站"));
        assertFalse(DidiIntent.isNewRideRequest("确认"));
        assertFalse(DidiIntent.isNewRideRequest("没有车型选择吗"));
        assertFalse(DidiIntent.isNewRideRequest("快车"));
        assertTrue(DidiIntent.isActiveFlowReply(
                "确认", com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM));
        assertFalse(DidiIntent.isActiveFlowReply(
                "帮我叫个车去机场",
                com.example.demo.agent.skill.didi.DidiRideSession.State.WAITING_LOCATION_CONFIRM));
    }

    @Test
    void mcdNewOrder_vsContinue() {
        assertTrue(McDonaldsIntent.isNewOrderRequest(
                "重新点一份巨无霸", McDonaldsSession.State.WAITING_SCENE));
        assertFalse(McDonaldsIntent.isNewOrderRequest(
                "外送", McDonaldsSession.State.WAITING_SCENE));
        assertFalse(McDonaldsIntent.isNewOrderRequest(
                "巨无霸", McDonaldsSession.State.WAITING_ITEMS));
    }

    @Test
    void travelNewPlan() {
        assertTrue(TravelIntent.isNewPlanRequest("改成规划去上海玩三天"));
        assertFalse(TravelIntent.isNewPlanRequest("确认"));
        assertFalse(TravelIntent.isNewPlanRequest("3天"));
    }

    @Test
    void routeDecision_newFactoriesClearSelf() {
        assertTrue(RouteDecision.didiNewEstimate().clearDidiSession());
        assertEquals(AgentRoute.DIDI, RouteDecision.didiNewEstimate().route());
        assertTrue(RouteDecision.mcdonaldsNew(McDonaldsIntent.Type.ORDER).clearMcdSession());
        assertTrue(RouteDecision.travelNew().clearTravelPending());
    }
}
