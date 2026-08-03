package com.example.demo.agent.skill;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.MemoryService;
import com.example.demo.agent.skill.didi.DidiRideSession;
import com.example.demo.agent.skill.didi.DidiRideSessionStore;
import com.example.demo.agent.skill.didi.DidiSkillExecutor;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSessionStore;
import com.example.demo.agent.skill.mcdonalds.McDonaldsSkillExecutor;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SSO：skill_invoke 不得对进行中滴滴空文本重开 estimate。
 */
class SkillInvokeServiceSsoTest {

    private ContextMemory contextMemory;
    private DidiSkillExecutor didiSkillExecutor;
    private DidiRideSessionStore didiSessionStore;
    private SkillExecutor travelSkillExecutor;
    private SkillInvokeService service;
    private ILinkClient client;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-03T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
        contextMemory = mock(ContextMemory.class);
        client = mock(ILinkClient.class);
        when(contextMemory.getReplyClient("u1")).thenReturn(client);
        didiSkillExecutor = mock(DidiSkillExecutor.class);
        didiSessionStore = new DidiRideSessionStore(clock, java.time.Duration.ofHours(2));
        travelSkillExecutor = mock(SkillExecutor.class);
        when(travelSkillExecutor.getPendingSnapshot(anyString())).thenReturn(Optional.empty());
        service = new SkillInvokeService(
                contextMemory,
                mock(MemoryService.class),
                mock(McDonaldsSkillExecutor.class),
                didiSkillExecutor,
                travelSkillExecutor,
                mock(McDonaldsSessionStore.class),
                didiSessionStore,
                mock(com.example.demo.agent.skill.travel.TravelTaskStore.class),
                mock(com.example.demo.agent.skill.culture.CultureTaskStore.class));
    }

    @Test
    void invoke_estimateWhileActive_blankMessageRejected() {
        didiSessionStore.save("u1", new DidiRideSession(
                DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东", "虹桥", "杭州", "", "", "", System.currentTimeMillis()));

        String result = service.invoke("u1", "", "didi", "estimate");

        assertTrue(result.startsWith("错误："));
        verifyNoInteractions(didiSkillExecutor);
    }

    @Test
    void invoke_estimateWhileActive_withUserTextBecomesContinue() throws Exception {
        didiSessionStore.save("u1", new DidiRideSession(
                DidiRideSession.State.ESTIMATE_LIMITED,
                "杭州东", "虹桥", "杭州", "", "", "", System.currentTimeMillis()));
        when(didiSkillExecutor.handleActiveSession(eq("u1"), eq("没有车型选择吗"), any()))
                .thenReturn(true);

        String result = service.invoke("u1", "没有车型选择吗", "didi", "estimate");

        assertFalse(result.startsWith("错误："));
        verify(didiSkillExecutor).handleActiveSession(eq("u1"), eq("没有车型选择吗"), any());
        verify(didiSkillExecutor, never()).handleRouted(anyString(), anyString(), any(), any());
    }
}
