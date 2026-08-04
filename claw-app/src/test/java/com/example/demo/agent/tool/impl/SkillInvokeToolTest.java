package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.skill.SkillInvokeService;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SkillInvokeToolTest {

    private SkillInvokeService skillInvokeService;
    private ContextMemory contextMemory;
    private SkillInvokeTool tool;

    @BeforeEach
    void setUp() {
        skillInvokeService = mock(SkillInvokeService.class);
        contextMemory = mock(ContextMemory.class);
        tool = new SkillInvokeTool(skillInvokeService);
    }

    @Test
    void execute_bindMcDonalds_delegatesToService() {
        when(skillInvokeService.invoke(eq("u1"), eq(""), eq("mcdonalds"), eq("bind")))
                .thenReturn("Skill 已执行");

        String result = tool.execute("u1", "{\"skill\":\"mcdonalds\",\"action\":\"bind\"}");

        assertEquals("Skill 已执行", result);
    }

    @Test
    void supports_bindPhrase() {
        when(skillInvokeService.hasActiveSkillSession(anyString())).thenReturn(false);

        assertTrue(tool.supports("u1", "帮我绑定麦当劳"));
    }

    @Test
    void execute_invalidAction_returnsError() {
        String result = tool.execute("u1", "{\"skill\":\"mcdonalds\",\"action\":\"invalid\"}");

        assertTrue(result.startsWith("错误："));
    }
}
