package com.example.demo.agent.skill.didi;

import com.example.demo.agent.routing.DidiRouteIntent;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.service.reply.ReplySender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 滴滴图：按路由与会话状态委托 {@link DidiSkillExecutor}。
 */
class DidiWorkflowGraphTest {

    private DidiSkillExecutor executor;
    private DidiRideSessionStore sessionStore;
    private ReplySender sender;
    private DidiWorkflowGraph graph;

    @BeforeEach
    void setUp() {
        executor = mock(DidiSkillExecutor.class);
        sessionStore = mock(DidiRideSessionStore.class);
        sender = mock(ReplySender.class);
        graph = new DidiWorkflowGraph(executor, sessionStore);
        when(sessionStore.get(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void invoke_didi_callsHandleRouted() throws Exception {
        RouteDecision decision = RouteDecision.didi(DidiRouteIntent.ESTIMATE);
        when(executor.handleRouted("u1", "打车去机场", sender, decision)).thenReturn(true);

        assertTrue(graph.invoke("u1", "打车去机场", sender, decision));

        verify(executor).handleRouted("u1", "打车去机场", sender, decision);
        verify(executor, never()).handleActiveSession(any(), any(), any());
    }

    @Test
    void invoke_continueChooseCar_callsHandleActiveSession() throws Exception {
        when(sessionStore.get("u1")).thenReturn(Optional.of(
                DidiRideSession.idle(1L).withState(DidiRideSession.State.WAITING_CAR_TYPE, 1L)));
        when(executor.handleActiveSession("u1", "快车", sender)).thenReturn(true);

        assertTrue(graph.invoke("u1", "快车", sender, RouteDecision.continueDidi()));

        verify(executor).handleActiveSession("u1", "快车", sender);
        verify(executor, never()).handleRouted(any(), any(), any(), any());
    }

    @Test
    void invoke_continueConfirm_callsHandleActiveSession() throws Exception {
        when(sessionStore.get("u1")).thenReturn(Optional.of(
                DidiRideSession.idle(1L).withState(DidiRideSession.State.WAITING_ORDER_CONFIRM, 1L)));
        when(executor.handleActiveSession("u1", "确认", sender)).thenReturn(true);

        assertTrue(graph.invoke("u1", "确认", sender, RouteDecision.continueDidi()));

        verify(executor).handleActiveSession("u1", "确认", sender);
        verify(executor, never()).handleRouted(any(), any(), any(), any());
    }

    @Test
    void invoke_chat_doesNotCallExecutor() throws Exception {
        assertFalse(graph.invoke("u1", "天气", sender, RouteDecision.chat()));

        verify(executor, never()).handleRouted(any(), any(), any(), any());
        verify(executor, never()).handleActiveSession(any(), any(), any());
    }
}
