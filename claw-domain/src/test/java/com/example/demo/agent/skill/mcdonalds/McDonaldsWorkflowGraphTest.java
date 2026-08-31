package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.routing.McDonaldsRouteIntent;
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
 * 麦当劳图：按路由与会话状态委托 {@link McDonaldsSkillExecutor}。
 */
class McDonaldsWorkflowGraphTest {

    private McDonaldsSkillExecutor executor;
    private McDonaldsSessionStore sessionStore;
    private ReplySender sender;
    private McDonaldsWorkflowGraph graph;

    @BeforeEach
    void setUp() {
        executor = mock(McDonaldsSkillExecutor.class);
        sessionStore = mock(McDonaldsSessionStore.class);
        sender = mock(ReplySender.class);
        graph = new McDonaldsWorkflowGraph(executor, sessionStore);
        when(sessionStore.get(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void invoke_order_callsHandleRouted() throws Exception {
        RouteDecision decision = RouteDecision.mcdonalds(McDonaldsRouteIntent.ORDER);
        when(executor.handleRouted("u1", "点个汉堡", sender, decision)).thenReturn(true);

        assertTrue(graph.invoke("u1", "点个汉堡", sender, decision));

        verify(executor).handleRouted("u1", "点个汉堡", sender, decision);
        verify(executor, never()).handleActiveSession(any(), any(), any());
    }

    @Test
    void invoke_queryOrder_callsHandleRouted() throws Exception {
        RouteDecision decision = RouteDecision.mcdonalds(McDonaldsRouteIntent.QUERY_ORDER);
        when(executor.handleRouted("u1", "我的订单", sender, decision)).thenReturn(true);

        assertTrue(graph.invoke("u1", "我的订单", sender, decision));

        verify(executor).handleRouted("u1", "我的订单", sender, decision);
        verify(executor, never()).handleActiveSession(any(), any(), any());
        verify(executor, never()).handleOrderInquiry(any(), any(), any());
    }

    @Test
    void invoke_continueBind_callsHandleActiveSession() throws Exception {
        when(sessionStore.get("u1")).thenReturn(Optional.of(
                McDonaldsSession.idle(1L).withState(McDonaldsSession.State.WAITING_BIND_PHONE, 1L)));
        when(executor.handleActiveSession("u1", "13812345678", sender)).thenReturn(true);

        assertTrue(graph.invoke("u1", "13812345678", sender, RouteDecision.continueMcdonalds()));

        verify(executor).handleActiveSession("u1", "13812345678", sender);
        verify(executor, never()).handleRouted(any(), any(), any(), any());
    }

    @Test
    void invoke_continuePayment_callsHandleActiveSession() throws Exception {
        when(sessionStore.get("u1")).thenReturn(Optional.of(
                McDonaldsSession.idle(1L).withState(McDonaldsSession.State.WAITING_PAYMENT, 1L)));
        when(executor.handleActiveSession("u1", "我已支付", sender)).thenReturn(true);

        assertTrue(graph.invoke("u1", "我已支付", sender, RouteDecision.continueMcdonalds()));

        verify(executor).handleActiveSession("u1", "我已支付", sender);
        verify(executor, never()).handleRouted(any(), any(), any(), any());
    }

    @Test
    void invoke_chat_doesNotCallExecutor() throws Exception {
        assertFalse(graph.invoke("u1", "优惠", sender, RouteDecision.chat()));

        verify(executor, never()).handleRouted(any(), any(), any(), any());
        verify(executor, never()).handleActiveSession(any(), any(), any());
    }
}
