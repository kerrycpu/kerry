package com.example.demo.agent.skill.travel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TravelIntentTest {

    @Test
    void isTrainOnlyQuery_matchesTicketPhrases() {
        assertTrue(TravelIntent.isTrainOnlyQuery("杭州到广东 8 月 12 日高铁票"));
        assertTrue(TravelIntent.isTrainOnlyQuery("查一下12306余票"));
    }

    @Test
    void isTrainOnlyQuery_rejectsPlanning() {
        assertFalse(TravelIntent.isTrainOnlyQuery("帮我规划去广东玩，顺便查车票"));
    }

    @Test
    void isTravelPlanningIntent_matchesPlanning() {
        assertTrue(TravelIntent.isTravelPlanningIntent("帮我规划去广东的行程"));
        assertTrue(TravelIntent.isTravelPlanningIntent("想出去玩不知道去哪"));
    }

    @Test
    void isSingleMobilityQuery_routeWithDateWithoutPlanning() {
        assertTrue(TravelIntent.isSingleMobilityQuery("杭州到广东 2026-08-12"));
        assertFalse(TravelIntent.isSingleMobilityQuery("帮我规划杭州到广东 3 天攻略"));
    }

    @Test
    void detectMode_guideVsPlanVsExplore() {
        assertEquals(TravelIntent.Mode.GUIDE, TravelIntent.detectMode("北京三日游攻略"));
        assertEquals(TravelIntent.Mode.PLAN, TravelIntent.detectMode("帮我规划去广东玩 3 天"));
        assertEquals(TravelIntent.Mode.PLAN, TravelIntent.detectMode("国庆北京5天行程"));
        assertEquals(TravelIntent.Mode.EXPLORE, TravelIntent.detectMode("不知道去哪玩"));
    }

    @Test
    void shouldAskDuration_notWhenAlreadyInMessage() {
        assertFalse(TravelIntent.shouldAskDuration("规划去广东玩 3 天"));
        assertFalse(TravelIntent.shouldAskDuration("北京三日游攻略"));
        assertTrue(TravelIntent.shouldAskDuration("帮我规划去广东玩"));
        assertTrue(TravelIntent.messageHasDuration("去广东玩 3 天"));
    }
}
