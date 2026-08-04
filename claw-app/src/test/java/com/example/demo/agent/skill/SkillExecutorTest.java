package com.example.demo.agent.skill;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.agent.skill.SkillStep.StepImportance;
import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.service.reply.IlinkReplySender;
import com.example.demo.service.reply.ReplySender;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SkillExecutorTest {

    private SkillRegistry skillRegistry;
    private LlmClient llmClient;
    private ToolRegistry toolRegistry;
    private ILinkClient client;
    private ReplySender sender;
    private SkillExecutor executor;

    @BeforeEach
    void setUp() {
        skillRegistry = mock(SkillRegistry.class);
        llmClient = mock(LlmClient.class);
        toolRegistry = mock(ToolRegistry.class);
        client = mock(ILinkClient.class);
        sender = IlinkReplySender.from(client);
        WeatherCityResolver weatherCityResolver = mock(WeatherCityResolver.class);
        when(weatherCityResolver.resolve(anyString(), anyString()))
                .thenAnswer(inv -> {
                    String hint = inv.getArgument(1, String.class);
                    return hint != null && !hint.isBlank() ? hint : inv.getArgument(0, String.class);
                });
        TrainStationResolver trainStationResolver = mock(TrainStationResolver.class);
        when(trainStationResolver.resolveToStation(anyString(), anyString()))
                .thenAnswer(inv -> inv.getArgument(0, String.class));
        when(trainStationResolver.resolveFromStation(anyString(), anyString()))
                .thenAnswer(inv -> inv.getArgument(0, String.class));
        executor = new SkillExecutor(
                skillRegistry, llmClient, toolRegistry, new ObjectMapper(),
                weatherCityResolver, trainStationResolver);
    }

    @Test
    void noMatch_returnsFalse() throws IOException {
        when(skillRegistry.match(anyString())).thenReturn(java.util.Optional.empty());

        boolean handled = executor.tryHandle("user", "hello", sender);

        assertFalse(handled);
        verify(client, never()).sendText(anyString(), anyString());
    }

    @Test
    void matchSkill_extractsSlotsAndSendsConfirmation() throws IOException {
        Skill skill = new TestTravelSkill();
        when(skillRegistry.match("帮我规划去北京的行程"))
                .thenReturn(java.util.Optional.of(new SkillRegistry.SkillMatchResult(skill, 0.85)));
        when(llmClient.call(contains("北京")))
                .thenReturn(LlmResponse.text("{\"origin\":\"上海\",\"destination\":\"北京\",\"date\":\"2026-08-01\"}"));
        when(skillRegistry.all()).thenReturn(List.of(skill));

        boolean handled = executor.tryHandle("user", "帮我规划去北京的行程", sender);

        assertTrue(handled);
        verify(client).sendText(eq("user"), contains("上海"));
        verify(client).sendText(eq("user"), contains("北京"));
        verify(client).sendText(eq("user"), contains("确认"));
    }

    @Test
    void confirmationYes_executesAndSummarizes() throws IOException {
        // 第一次：匹配 Skill，发送确认
        Skill skill = new TestTravelSkill();
        when(skillRegistry.match("帮我规划去北京的行程"))
                .thenReturn(java.util.Optional.of(new SkillRegistry.SkillMatchResult(skill, 0.85)));
        when(llmClient.call(contains("北京")))
                .thenReturn(LlmResponse.text("{\"origin\":\"上海\",\"destination\":\"北京\"}"));
        when(skillRegistry.all()).thenReturn(List.of(skill));
        executor.tryHandle("user", "帮我规划去北京的行程", sender);

        // 第二次：用户确认
        when(toolRegistry.execute(eq("weather"), eq("user"), anyString()))
                .thenReturn("北京 26°C 晴");
        when(llmClient.call(contains("查询结果")))
                .thenReturn(LlmResponse.text("根据查询结果，为你规划如下行程..."));

        boolean handled = executor.tryHandle("user", "确认", sender);

        assertTrue(handled);
        verify(client).sendText(eq("user"), contains("正在查询"));
        verify(toolRegistry).execute(eq("weather"), eq("user"), anyString());
        verify(client).sendText(eq("user"), contains("行程"));
    }

    @Test
    void confirmationCancel_aborts() throws IOException {
        Skill skill = new TestTravelSkill();
        when(skillRegistry.match("帮我规划去北京的行程"))
                .thenReturn(java.util.Optional.of(new SkillRegistry.SkillMatchResult(skill, 0.85)));
        when(llmClient.call(contains("北京")))
                .thenReturn(LlmResponse.text("{\"origin\":\"上海\",\"destination\":\"北京\"}"));
        when(skillRegistry.all()).thenReturn(List.of(skill));
        executor.tryHandle("user", "帮我规划去北京的行程", sender);

        // 用户取消
        boolean handled = executor.tryHandle("user", "取消", sender);

        assertTrue(handled);
        verify(client).sendText(eq("user"), contains("已取消"));
        verify(client, never()).sendText(eq("user"), contains("正在为你规划"));
    }

    // ── 测试用 Skill ──

    static class TestTravelSkill implements Skill {
        @Override public String name() { return "travel"; }
        @Override public String description() { return "出行旅游规划"; }
        @Override
        public SlotSchema slotSchema() {
            return new SlotSchema(List.of(
                    new SlotSchema.SlotDef("origin", "出发地", true),
                    new SlotSchema.SlotDef("destination", "目的地", true),
                    new SlotSchema.SlotDef("date", "出发日期", false)));
        }
        @Override
        public List<SkillStep> steps(SkillContext ctx) {
            return List.of(
                    new SkillStep("查天气", "weather",
                            "{\"city\":\"{slots.destination}\"}",
                            StepImportance.REQUIRED));
        }
        @Override
        public String summaryPrompt(SkillContext ctx) {
            return "请汇总以下查询结果生成行程方案。";
        }
    }
}
