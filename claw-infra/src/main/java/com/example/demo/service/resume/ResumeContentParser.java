package com.example.demo.service.resume;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 简历结构化内容的 JSON 解析与序列化工具。
 *
 * <p>非法 JSON 或缺少非空 {@code basics.name} 时 {@link #parse(String)} 返回 empty，
 * 供 Workflow / Extractor 安全降级。LLM 常把电话写成 JSON 数字，解析前会先转成字符串。</p>
 */
public final class ResumeContentParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ResumeContentParser() {
    }

    /**
     * 将 JSON 解析为 {@link ResumeContent}。
     *
     * @param json 简历内容 JSON；可为 null
     * @return 合法且含非空姓名时返回内容；否则 empty
     */
    public static Optional<ResumeContent> parse(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode root = MAPPER.readTree(stringifyLeafNumbers(json));
            ResumeContent content = MAPPER.convertValue(root, ResumeContent.class);
            if (content == null || content.basics() == null) {
                return Optional.empty();
            }
            String name = content.basics().name();
            if (name == null || name.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(content);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * 将简历内容序列化为 JSON，供二次精简回写。
     *
     * @param content 已校验的简历内容
     * @return JSON 字符串
     * @throws IllegalArgumentException content 为 null
     * @throws IllegalStateException    序列化失败
     */
    public static String toJson(ResumeContent content) {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }
        try {
            return MAPPER.writeValueAsString(content);
        } catch (Exception e) {
            throw new IllegalStateException("failed to serialize ResumeContent", e);
        }
    }

    /**
     * 把对象里的数字叶子改成字符串，避免电话/日期被当成 JSON number 后映射失败。
     *
     * @param json 原始 JSON
     * @return 数字叶子已转字符串的 JSON；解析失败则返回原文
     */
    static String stringifyLeafNumbers(String json) {
        try {
            JsonNode root = MAPPER.readTree(json);
            stringify(root);
            return MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            return json;
        }
    }

    private static void stringify(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            ArrayList<Map.Entry<String, JsonNode>> entries = new ArrayList<>();
            obj.properties().forEach(entries::add);
            for (var entry : entries) {
                JsonNode value = entry.getValue();
                if (value != null && value.isNumber()) {
                    obj.put(entry.getKey(), value.asText());
                } else {
                    stringify(value);
                }
            }
            return;
        }
        if (node != null && node.isArray()) {
            for (JsonNode child : node) {
                stringify(child);
            }
        }
    }
}
