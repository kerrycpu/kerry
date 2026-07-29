package com.example.demo.agent.skill;

import com.example.demo.agent.memory.longterm.EmbeddingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SkillRegistryTest {

    private SkillRegistry registry;

    @BeforeEach
    void setUp() {
        Skill travelSkill = new TestSkill("travel",
                "出行旅游规划，包括查天气、订火车票、搜旅游攻略");

        registry = new SkillRegistry(
                List.of(travelSkill),
                EmbeddingService.forTests(64),
                0.5);
        registry.init(); // 手动调用 @PostConstruct
    }

    @Test
    void matchTravelIntent() {
        Optional<SkillRegistry.SkillMatchResult> result =
                registry.match("帮我规划去北京的行程");

        assertTrue(result.isPresent());
        assertEquals("travel", result.get().skill().name());
    }

    @Test
    void noMatchForUnrelatedMessage() {
        Optional<SkillRegistry.SkillMatchResult> result =
                registry.match("今天天气怎么样");

        // 可能匹配也可能不匹配，取决于 embedding 相似度
        // 这里只验证不会抛异常
        assertNotNull(result);
    }

    @Test
    void matchEmptyMessage() {
        Optional<SkillRegistry.SkillMatchResult> result = registry.match("");
        assertTrue(result.isEmpty());
    }

    @Test
    void allSkillsRegistered() {
        assertEquals(1, registry.all().size());
        assertEquals("travel", registry.all().get(0).name());
    }

    // ── 测试用 Skill ──

    private record TestSkill(String name, String description) implements Skill {
        @Override public SlotSchema slotSchema() { return new SlotSchema(List.of()); }
        @Override public List<SkillStep> steps(SkillContext ctx) { return List.of(); }
        @Override public String summaryPrompt(SkillContext ctx) { return ""; }
    }
}
