package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import com.example.demo.agent.skill.resume.ResumeIntent;
import com.example.demo.agent.skill.resume.ResumeWorkflowExecutor;
import com.example.demo.service.reply.ReplySender;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 一页简历路由贡献者：快路与分发。
 */
class ResumeRouteContributorTest {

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
        ResumeWorkflowExecutor executor = mock(ResumeWorkflowExecutor.class);
        ResumeRouteContributor contributor = new ResumeRouteContributor(executor);

        Optional<RouteDecision> decision =
                contributor.tryFastRoute("帮我做一页简历", RouteContext.empty("u1"));

        assertTrue(decision.isPresent());
        assertEquals(AgentRoute.RESUME, decision.get().route());
    }

    @Test
    void tryFastRoute_weather_doesNotEnterResume() {
        ResumeWorkflowExecutor executor = mock(ResumeWorkflowExecutor.class);
        ResumeRouteContributor contributor = new ResumeRouteContributor(executor);

        assertTrue(contributor.tryFastRoute("今天天气", RouteContext.empty("u1")).isEmpty());
    }

    @Test
    void resumeFactoryRoutes() {
        assertEquals(AgentRoute.RESUME, RouteDecision.resume().route());
    }

    @Test
    void dispatch_resume_callsExecutor() throws Exception {
        ResumeWorkflowExecutor executor = mock(ResumeWorkflowExecutor.class);
        ReplySender sender = mock(ReplySender.class);
        ResumeRouteContributor contributor = new ResumeRouteContributor(executor);

        boolean handled = contributor.dispatch("u1", "帮我做一页简历", sender, RouteDecision.resume());

        assertTrue(handled);
        verify(executor).handle("u1", "帮我做一页简历", sender);
    }

    @Test
    void dispatch_nonResume_returnsFalse() throws Exception {
        ResumeWorkflowExecutor executor = mock(ResumeWorkflowExecutor.class);
        ResumeRouteContributor contributor = new ResumeRouteContributor(executor);

        assertFalse(contributor.dispatch("u1", "天气", mock(ReplySender.class), RouteDecision.chat()));
        verifyNoInteractions(executor);
    }
}
