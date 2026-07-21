package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ToolListTool 工具列表查询工具测试。
 */
class ToolListToolTest {

    /**
     * 应支持工具元信息类询问。
     */
    @Test
    void supportsMetaToolInquiries() {
        ToolListTool tool = new ToolListTool(List.of(stubWeather()));

        assertTrue(tool.supports("现在系统里有什么tool能用"));
        assertTrue(tool.supports("没有天气查询的tool吗"));
        assertTrue(tool.supports("有没有 weather 这个工具"));
        assertFalse(tool.supports("北京天气怎么样"));
    }

    /**
     * 执行结果应列出已注册工具（不含自身）。
     */
    @Test
    void executeListsRegisteredToolsExceptSelf() {
        ToolListTool tool = new ToolListTool(List.of(stubWeather(), stubVoiceList()));

        String catalog = tool.execute("");

        assertTrue(catalog.contains("weather"));
        assertTrue(catalog.contains("查天气"));
        assertTrue(catalog.contains("voice_list"));
        assertFalse(catalog.contains("- tool_list:"));
    }

    private static Tool stubWeather() {
        return new Tool() {
            @Override public String name() { return "weather"; }
            @Override public String description() { return "查天气"; }
            @Override public String execute(String input) { return ""; }
        };
    }

    private static Tool stubVoiceList() {
        return new Tool() {
            @Override public String name() { return "voice_list"; }
            @Override public String description() { return "列音色"; }
            @Override public String execute(String input) { return ""; }
        };
    }
}
