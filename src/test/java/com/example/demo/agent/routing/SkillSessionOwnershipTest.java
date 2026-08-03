package com.example.demo.agent.routing;

import com.example.demo.agent.skill.didi.DidiRideSession;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkillSessionOwnershipTest {

    @Test
    void didiDoneAndIdleNotActive() {
        assertFalse(SkillSessionOwnership.isDidiActive("IDLE"));
        assertFalse(SkillSessionOwnership.isDidiActive("DONE"));
        assertFalse(SkillSessionOwnership.isDidiActive(DidiRideSession.State.DONE));
        assertTrue(SkillSessionOwnership.isDidiActive("WAITING_CAR_TYPE"));
        assertTrue(SkillSessionOwnership.isDidiActive("ESTIMATE_LIMITED"));
    }

    @Test
    void hasActiveSkillSession_excludesDidiDone() {
        RouteContext ctx = new RouteContext(
                "u1", "DONE", "A", "B", "杭州",
                false, "", "", RouteContext.MCD_IDLE, "", "", "", "",
                false, "", "");
        assertFalse(SkillSessionOwnership.hasActiveSkillSession(ctx));
    }

    @Test
    void sanitizeClearFlags_continueDidiCannotClearSelf() {
        RouteDecision raw = new RouteDecision(
                AgentRoute.CONTINUE_DIDI, false, true, false,
                null, null, "", "", "", "");
        RouteDecision safe = AgentMessageRouter.sanitizeClearFlags(raw);
        assertFalse(safe.clearDidiSession());
        assertEquals(AgentRoute.CONTINUE_DIDI, safe.route());
    }
}
