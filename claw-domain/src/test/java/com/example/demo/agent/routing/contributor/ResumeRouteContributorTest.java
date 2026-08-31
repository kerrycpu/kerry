package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.resume.ResumeIntent;
import com.example.demo.agent.skill.resume.ResumeWorkflowGraph;
import com.example.demo.service.reply.ReplySender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 一页简历路由贡献者：快路与分发。
 */
class ResumeRouteContributorTest {

    private ContextMemory contextMemory;
    private ResumeWorkflowGraph graph;
    private ResumeRouteContributor contributor;

    @BeforeEach
    void setUp() {
        contextMemory = mock(ContextMemory.class);
        graph = mock(ResumeWorkflowGraph.class);
        contributor = new ResumeRouteContributor(graph, contextMemory);
        when(contextMemory.hasResumeDraft(anyString())).thenReturn(false);
    }

    @Test
    void looksLikeResumeRequest_requiresVerbWithResume() {
        assertTrue(ResumeIntent.looksLikeResumeRequest("帮我做一页简历"));
        assertTrue(ResumeIntent.looksLikeResumeRequest("优化一下简历"));
        assertTrue(ResumeIntent.looksLikeResumeRequest("把内容压成一页简历"));
        assertFalse(ResumeIntent.looksLikeResumeRequest("今天天气"));
        assertFalse(ResumeIntent.looksLikeResumeRequest("我的简历怎么样"));
        assertFalse(ResumeIntent.looksLikeResumeRequest("帮我叫车"));
    }

    @Test
    void tryFastRoute_onePageResume_entersResume() {
        Optional<RouteDecision> decision =
                contributor.tryFastRoute("帮我做一页简历", RouteContext.empty("u1"));

        assertTrue(decision.isPresent());
        assertEquals(AgentRoute.RESUME, decision.get().route());
    }

    @Test
    void tryFastRoute_weather_doesNotEnterResume() {
        assertTrue(contributor.tryFastRoute("今天天气", RouteContext.empty("u1")).isEmpty());
    }

    @Test
    void tryFastRoute_draftRevision_entersResume() {
        when(contextMemory.hasResumeDraft("u1")).thenReturn(true);
        Optional<RouteDecision> decision =
                contributor.tryFastRoute("把专业技能分段", RouteContext.empty("u1"));
        assertTrue(decision.isPresent());
        assertEquals(AgentRoute.RESUME, decision.get().route());
    }

    @Test
    void tryFastRoute_longDraftRevision_entersResume() {
        when(contextMemory.hasResumeDraft("u1")).thenReturn(true);
        String instruction = "专业技能里面的语言还没删掉，还有技术栈不要和后面的内容作为同一样式。"
                + "要有区分。".repeat(30);
        Optional<RouteDecision> decision =
                contributor.tryFastRoute(instruction, RouteContext.empty("u1"));
        assertTrue(decision.isPresent());
        assertEquals(AgentRoute.RESUME, decision.get().route());
    }

    @Test
    void tryFastRoute_draftPlusPhoto_entersResume() {
        when(contextMemory.hasResumeDraft("u1")).thenReturn(true);
        Optional<RouteDecision> decision =
                contributor.tryFastRoute("[图片消息]", RouteContext.empty("u1"));
        assertTrue(decision.isPresent());
        assertEquals(AgentRoute.RESUME, decision.get().route());
    }

    @Test
    void resumeFactoryRoutes() {
        assertEquals(AgentRoute.RESUME, RouteDecision.resume().route());
    }

    @Test
    void dispatch_resume_callsGraph() throws Exception {
        ReplySender sender = mock(ReplySender.class);

        boolean handled = contributor.dispatch("u1", "帮我做一页简历", sender, RouteDecision.resume());

        assertTrue(handled);
        verify(graph).invoke("u1", "帮我做一页简历", sender);
    }

    @Test
    void dispatch_nonResume_returnsFalse() throws Exception {
        assertFalse(contributor.dispatch("u1", "天气", mock(ReplySender.class), RouteDecision.chat()));
        verifyNoInteractions(graph);
    }
}
