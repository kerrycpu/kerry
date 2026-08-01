package com.example.demo.agent.routing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AgentSuspendStackTest {

    @Test
    void pushAndPop() {
        AgentSuspendStack stack = new AgentSuspendStack();
        stack.push("u1", AgentRoute.CONTINUE_DIDI, "等待选车型");
        SuspendFrame frame = stack.pop("u1").orElseThrow();
        assertEquals(AgentRoute.CONTINUE_DIDI, frame.route());
        assertEquals("等待选车型", frame.summary());
        assertTrue(stack.pop("u1").isEmpty());
    }
}
