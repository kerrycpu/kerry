package com.example.demo.agent.llm;

import com.example.demo.agent.tool.ToolRegistry;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 将现有 {@link ToolRegistry} 的 OpenAI tools 描述转为 LangChain4j {@link ToolSpecification}。
 *
 * <p>不去重、不按 disabled 再过滤：这些已在 {@link ToolRegistry#buildOpenAiTools} 与
 * {@link LlmService} 循环中处理。执行仍委托注册表。</p>
 */
@Slf4j
@Component
public class LangChain4jToolBridge {

    private final ToolRegistry toolRegistry;
    private final ObjectMapper objectMapper;

    /**
     * @param toolRegistry 现有工具注册表
     * @param objectMapper JSON 映射（把 function 节点规范成 Map）
     */
    public LangChain4jToolBridge(ToolRegistry toolRegistry, ObjectMapper objectMapper) {
        this.toolRegistry = toolRegistry;
        this.objectMapper = objectMapper;
    }

    /**
     * 按用户与本轮原文构建 LangChain4j 工具规格列表。
     *
     * @param userId      用户 ID；可为 null
     * @param userMessage 本轮用户原文；可为 null
     * @return 与 {@link ToolRegistry#buildOpenAiTools} 对应的规格；畸形项会跳过
     */
    public List<ToolSpecification> specifications(String userId, String userMessage) {
        return fromOpenAiTools(toolRegistry.buildOpenAiTools(userId, userMessage));
    }

    /**
     * 把已过滤的 OpenAI tools 数组转成 LangChain4j 规格（供编排循环使用，避免再次查注册表）。
     *
     * @param openaiTools {@link ToolRegistry#buildOpenAiTools} 或 LlmService 过滤后的列表；可为 null
     * @return 规格列表；空或畸形项会被跳过
     */
    public List<ToolSpecification> fromOpenAiTools(List<Map<String, Object>> openaiTools) {
        if (openaiTools == null || openaiTools.isEmpty()) {
            return List.of();
        }
        List<ToolSpecification> specs = new ArrayList<>();
        for (Map<String, Object> item : openaiTools) {
            ToolSpecification spec = toSpecification(item);
            if (spec != null) {
                specs.add(spec);
            }
        }
        return specs;
    }

    /**
     * 执行工具，完全委托 {@link ToolRegistry#execute}。
     *
     * @param userId         用户 ID；可为 null
     * @param toolName       工具名
     * @param argumentsJson  参数 JSON
     * @param userMessage    本轮用户原文；可为 null
     * @return 工具执行结果文本
     */
    public String execute(String userId, String toolName, String argumentsJson, String userMessage) {
        return toolRegistry.execute(toolName, userId, argumentsJson, userMessage);
    }

    private ToolSpecification toSpecification(Map<String, Object> openaiTool) {
        if (openaiTool == null) {
            return null;
        }
        Map<String, Object> function = asMap(openaiTool.get("function"));
        if (function == null) {
            log.warn("跳过无 function 的 tool 项");
            return null;
        }
        Object nameObj = function.get("name");
        if (nameObj == null || nameObj.toString().isBlank()) {
            log.warn("跳过无 name 的 tool 项");
            return null;
        }
        String name = nameObj.toString();
        String description = function.get("description") == null ? "" : function.get("description").toString();
        JsonObjectSchema schema = toObjectSchema(function.get("parameters"));
        return ToolSpecification.builder()
                .name(name)
                .description(description)
                .parameters(schema)
                .build();
    }

    private JsonObjectSchema toObjectSchema(Object parameters) {
        Map<String, Object> map = asMap(parameters);
        if (map == null) {
            return JsonObjectSchema.builder().build();
        }
        JsonObjectSchema.Builder builder = JsonObjectSchema.builder();
        Object description = map.get("description");
        if (description instanceof String text && !text.isBlank()) {
            builder.description(text);
        }
        Map<String, Object> properties = asMap(map.get("properties"));
        if (properties != null) {
            for (Map.Entry<String, Object> entry : properties.entrySet()) {
                builder.addProperty(entry.getKey(), toElement(entry.getValue()));
            }
        }
        List<String> required = stringList(map.get("required"));
        if (!required.isEmpty()) {
            builder.required(required);
        }
        return builder.build();
    }

    private JsonSchemaElement toElement(Object node) {
        Map<String, Object> map = asMap(node);
        if (map == null) {
            return new JsonStringSchema();
        }
        List<String> enumValues = stringList(map.get("enum"));
        if (!enumValues.isEmpty()) {
            JsonEnumSchema.Builder enumBuilder = JsonEnumSchema.builder().enumValues(enumValues);
            if (map.get("description") instanceof String text && !text.isBlank()) {
                enumBuilder.description(text);
            }
            return enumBuilder.build();
        }
        String type = map.get("type") == null ? "string" : map.get("type").toString();
        String description = map.get("description") instanceof String text ? text : null;
        return switch (type) {
            case "integer" -> description == null
                    ? new JsonIntegerSchema()
                    : JsonIntegerSchema.builder().description(description).build();
            case "number" -> description == null
                    ? new JsonNumberSchema()
                    : JsonNumberSchema.builder().description(description).build();
            case "boolean" -> description == null
                    ? new JsonBooleanSchema()
                    : JsonBooleanSchema.builder().description(description).build();
            case "object" -> toObjectSchema(map);
            case "array" -> {
                JsonArraySchema.Builder arrayBuilder = JsonArraySchema.builder();
                if (description != null && !description.isBlank()) {
                    arrayBuilder.description(description);
                }
                if (map.containsKey("items")) {
                    arrayBuilder.items(toElement(map.get("items")));
                }
                yield arrayBuilder.build();
            }
            default -> description == null
                    ? new JsonStringSchema()
                    : JsonStringSchema.builder().description(description).build();
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    copy.put(entry.getKey().toString(), entry.getValue());
                }
            }
            return copy;
        }
        try {
            return objectMapper.convertValue(value, Map.class);
        } catch (Exception e) {
            log.warn("无法把 tool 节点转为 Map: {}", e.getMessage());
            return null;
        }
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (item != null && !item.toString().isBlank()) {
                result.add(item.toString());
            }
        }
        return result;
    }
}
