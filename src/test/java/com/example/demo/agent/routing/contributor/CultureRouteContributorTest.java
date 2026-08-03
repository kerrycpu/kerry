package com.example.demo.agent.routing.contributor;

import com.example.demo.agent.routing.AgentRoute;
import com.example.demo.agent.routing.RouteContext;
import com.example.demo.agent.routing.RouteDecision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Culture 快速路由规则测试。
 */
class CultureRouteContributorTest {

    @Test
    void looksLikeCultureIntent_suzhouEmbroidery() {
        assertTrue(CultureRouteContributor.looksLikeCultureIntent("介绍一下苏绣"));
        assertTrue(CultureRouteContributor.looksLikeCultureIntent("非遗剪纸"));
        assertFalse(CultureRouteContributor.looksLikeCultureIntent("国庆北京5天行程"));
        assertFalse(CultureRouteContributor.looksLikeCultureIntent("帮我叫车"));
    }

    @Test
    void cultureFactoryRoutes() {
        assertEquals(AgentRoute.CULTURE, RouteDecision.culture().route());
        assertEquals(AgentRoute.CONTINUE_CULTURE, RouteDecision.continueCulture().route());
        assertFalse(RouteContext.empty("u1").culturePending());
    }
}
