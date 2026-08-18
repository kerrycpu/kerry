package com.example.demo.agent.skill.culture;

import com.example.demo.agent.llm.LlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * CultureCapabilityPlanner 规则优先测试。
 */
class CultureCapabilityPlannerTest {

    private CultureCapabilityPlanner planner;

    @BeforeEach
    void setUp() {
        planner = new CultureCapabilityPlanner(mock(LlmClient.class), new ObjectMapper());
    }

    @Test
    void plan_influenceQuestionUsesGraphLookup() {
        CulturePlan plan = planner.plan("中国怎么影响日本", "", CultureTaskContext.empty(0));

        assertEquals(List.of(CultureCapability.GRAPH_LOOKUP, CultureCapability.EXPLAIN), plan.capabilities());
        assertTrue(plan.askUser().isBlank());
    }

    @Test
    void plan_introSuzhouEmbroidery() {
        CulturePlan plan = planner.plan("介绍一下苏绣", "", CultureTaskContext.empty(0));

        assertEquals(List.of(CultureCapability.LOOKUP, CultureCapability.EXPLAIN), plan.capabilities());
        assertEquals("苏绣", plan.topic());
        assertTrue(plan.askUser().isBlank());
    }

    @Test
    void plan_identifyFromVision() {
        CulturePlan plan = planner.plan("这是什么", "画面是一张红色京剧脸谱", CultureTaskContext.empty(0));

        assertEquals(List.of(CultureCapability.IDENTIFY, CultureCapability.EXPLAIN), plan.capabilities());
        assertTrue(plan.visualDesc().contains("脸谱"));
    }

    @Test
    void plan_askWhenNoTopic() {
        CulturePlan plan = planner.plan("你好", "", CultureTaskContext.empty(0));

        assertTrue(plan.capabilities().isEmpty());
        assertTrue(plan.askUser().contains("非遗"));
    }
}
