package com.example.demo.agent.llm;

import com.example.demo.agent.tool.ToolRegistry;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link LangChain4jToolBridge}：OpenAI tools map 转 ToolSpecification，执行委托注册表。
 */
class LangChain4jToolBridgeTest {

    @Test
    void copiesNameDescriptionAndPropertyKeys() {
        ToolRegistry registry = mock(ToolRegistry.class);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", Map.of("city", Map.of("type", "string")));
        params.put("required", List.of("city"));
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", "weather");
        fn.put("description", "查天气");
        fn.put("parameters", params);
        when(registry.buildOpenAiTools("u", "北京天气"))
                .thenReturn(List.of(Map.of("type", "function", "function", fn)));

        LangChain4jToolBridge bridge = new LangChain4jToolBridge(registry, new ObjectMapper());
        ToolSpecification spec = bridge.specifications("u", "北京天气").get(0);
        assertEquals("weather", spec.name());
        assertEquals("查天气", spec.description());
        assertNotNull(spec.parameters());
        assertTrue(spec.parameters() instanceof JsonObjectSchema schema
                && schema.properties().containsKey("city"));
    }

    @Test
    void executeDelegatesToRegistry() {
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.execute("weather", "u", "{\"city\":\"武汉\"}", "原文"))
                .thenReturn("晴");
        LangChain4jToolBridge bridge = new LangChain4jToolBridge(registry, new ObjectMapper());
        assertEquals("晴", bridge.execute("u", "weather", "{\"city\":\"武汉\"}", "原文"));
    }

    @Test
    void nullParametersYieldEmptySchema() {
        ToolRegistry registry = mock(ToolRegistry.class);
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", "ping");
        fn.put("description", "无参");
        when(registry.buildOpenAiTools("u", "hi"))
                .thenReturn(List.of(Map.of("type", "function", "function", fn)));

        LangChain4jToolBridge bridge = new LangChain4jToolBridge(registry, new ObjectMapper());
        JsonObjectSchema schema = bridge.specifications("u", "hi").get(0).parameters();
        assertNotNull(schema);
        assertTrue(schema.properties().isEmpty());
    }
}
