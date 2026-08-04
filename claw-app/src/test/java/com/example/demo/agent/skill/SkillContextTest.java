package com.example.demo.agent.skill;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SkillContext 占位符解析测试。
 */
class SkillContextTest {

    @Test
    void resolveWeatherCity_prefersCitySlot() {
        SkillContext ctx = new SkillContext("user", "去庐山");
        ctx.putSlot("destination", "庐山");
        ctx.putSlot("city", "九江");

        assertEquals("九江", ctx.weatherCity());
        assertEquals("{\"city\":\"九江\"}", ctx.resolve("{\"city\":\"{weather_city}\"}"));
    }

    @Test
    void resolveWeatherCity_normalizesScenicDestination() {
        SkillContext ctx = new SkillContext("user", "去千岛湖");
        ctx.putSlot("destination", "千岛湖");
        ctx.putSlot("weather_city", "淳安");

        assertEquals("淳安", ctx.weatherCity());
    }

    @Test
    void resolveTrainTo_prefersTrainToSlot() {
        SkillContext ctx = new SkillContext("user", "去黔东南");
        ctx.putSlot("destination", "黔东南");
        ctx.putSlot("train_to", "凯里南");

        assertEquals("凯里南", ctx.trainToStation());
        assertTrue(ctx.resolve("{\"to\":\"{train_to}\"}").contains("凯里南"));
    }

    @Test
    void resolveTrainFrom_fallsBackToOrigin() {
        SkillContext ctx = new SkillContext("user", "从杭州出发");
        ctx.putSlot("origin", "杭州");

        assertEquals("杭州", ctx.trainFromStation());
    }
}
