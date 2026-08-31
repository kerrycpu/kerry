package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.workflow.McDonaldsOrderRecord;
import com.example.demo.agent.routing.AgentSuspendStack;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.service.mcdonalds.McDonaldsOrderService;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import com.example.demo.service.mcdonalds.PaymentQrService;
import com.example.demo.service.sms.SmsVerificationService;
import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class McDonaldsSkillExecutorTest {

    private McDonaldsSessionStore sessionStore;
    private McDonaldsSkillExecutor executor;
    private McDonaldsTurnClassifier turnClassifier;
    private ContextMemory contextMemory;
    private ILinkClient client;
    private ReplySender sender;

    private McDonaldsOrderService orderService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-07-30T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        sessionStore = new McDonaldsSessionStore(clock, Duration.ofHours(2));
        contextMemory = new ContextMemory(clock, Duration.ofHours(2), 1000);
        turnClassifier = mock(McDonaldsTurnClassifier.class);
        orderService = mock(McDonaldsOrderService.class);
        client = mock(ILinkClient.class);
        sender = IlinkReplySender.from(client);

        executor = new McDonaldsSkillExecutor(
                sessionStore,
                mock(McDonaldsUserBindingStore.class),
                mock(SmsVerificationService.class),
                orderService,
                mock(McDonaldsOrderFlow.class),
                mock(PaymentQrService.class),
                turnClassifier,
                contextMemory,
                mock(AgentSuspendStack.class),
                new DidiRideSessionStore(clock, Duration.ofHours(2)),
                new ObjectMapper());
    }

    @Test
    void handleActiveSession_cancelDuringPayment_finishesSession() throws Exception {
        sessionStore.save("u1", new McDonaldsSession(
                McDonaldsSession.State.WAITING_PAYMENT,
                "ORDER", "", 2, "12345", "67890", "addr1",
                "[]", "¥30", "1030927780000659981142158922", "https://pay.example/h5",
                sessionStore.now()));
        when(turnClassifier.classify(eq("取消订单"), any())).thenReturn(
                new McDonaldsTurnClassifier.TurnClassification(McDonaldsTurnClassifier.TurnIntent.CANCEL));
        when(orderService.call(eq("u1"), eq("cancel-order"), any())).thenReturn(McDonaldsOutcome.fail("unsupported"));
        when(orderService.call(eq("u1"), eq("query-order"), any())).thenReturn(
                McDonaldsOutcome.ok("订单状态：待支付", "{}"));

        boolean handled = executor.handleActiveSession("u1", "取消订单", sender);

        assertTrue(handled);
        verify(client).sendText(eq("u1"), contains("已在对话中放弃支付"));
        verify(client, never()).sendImage(anyString(), any(), anyString(), anyString());
        assertTrue(sessionStore.get("u1").isEmpty());
    }

    @Test
    void handleOrderInquiry_listsSessionOrders() throws Exception {
        contextMemory.saveMcDonaldsOrder("u1", new McDonaldsOrderRecord(
                "1030359880000793828467024741", "待支付", "待支付"));
        McDonaldsUserBindingStore bindingStore = mock(McDonaldsUserBindingStore.class);
        when(bindingStore.isBound("u1")).thenReturn(true);
        McDonaldsSkillExecutor inquiryExecutor = new McDonaldsSkillExecutor(
                sessionStore, bindingStore, mock(SmsVerificationService.class),
                mock(McDonaldsOrderService.class), mock(McDonaldsOrderFlow.class),
                mock(PaymentQrService.class), turnClassifier, contextMemory,
                mock(AgentSuspendStack.class),
                new DidiRideSessionStore(Clock.systemDefaultZone(), Duration.ofHours(2)),
                new ObjectMapper());

        boolean handled = inquiryExecutor.handleOrderInquiry("u1", "我的订单", sender);

        assertTrue(handled);
        verify(client).sendText(eq("u1"), contains("1030359880000793828467024741"));
    }
}
