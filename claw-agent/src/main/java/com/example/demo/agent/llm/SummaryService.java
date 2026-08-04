package com.example.demo.agent.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话摘要服务：调本地 Ollama 小模型做滚动摘要，不调主 LLM。
 *
 * <p>摘要用轻量模型（qwen2.5:1.5b），速度快、成本低。失败时返回空字符串，不阻断主流程。</p>
 */
@Slf4j
@Component
public class SummaryService {

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();
    private final String apiUrl;
    private final String apiKey;
    private final String model;
    private final boolean enabled;

    public SummaryService(
            ObjectMapper objectMapper,
            @Value("${agent.memory.summary.api.url:http://localhost:11434/v1/chat/completions}") String apiUrl,
            @Value("${agent.memory.summary.api.key:ollama}") String apiKey,
            @Value("${agent.memory.summary.model:qwen2.5:1.5b}") String model) {
        this.objectMapper = objectMapper;
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.enabled = apiKey != null && !apiKey.isBlank();
    }

    /**
     * 对一段对话做摘要。
     *
     * @param dialogue 格式化的对话文本
     * @return 摘要；失败时返回空字符串
     */
    public String summarizeDialogue(String dialogue) {
        if (!enabled || dialogue == null || dialogue.isBlank()) {
            return "";
        }
        String prompt = """
                请将以下对话浓缩为一句简短摘要（不超过 50 字），只输出摘要内容，不要输出任何前缀或解释：

                """ + dialogue;
        return call(prompt);
    }

    /**
     * 合并旧摘要 + 新对话，生成统一摘要。
     *
     * @param oldSummary 已有摘要
     * @param dialogue   新对话文本
     * @return 合并后的摘要；失败时返回空字符串或旧摘要
     */
    public String mergeSummary(String oldSummary, String dialogue) {
        if (!enabled || dialogue == null || dialogue.isBlank()) {
            return oldSummary != null ? oldSummary : "";
        }
        String prompt = String.format("""
                已有摘要：%s

                请将以上已有摘要与以下新对话合并为一句简短摘要（不超过 50 字），只输出合并后的摘要，不要输出任何前缀或解释：

                %s""", oldSummary, dialogue);
        String result = call(prompt);
        return result.isBlank() ? (oldSummary != null ? oldSummary : "") : result;
    }

    private String call(String prompt) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
            body.put("stream", false);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);

            String response = restTemplate.postForObject(apiUrl, new HttpEntity<>(body, headers), String.class);
            return extractContent(response);
        } catch (Exception e) {
            log.warn("摘要服务调用失败: {}", e.getMessage());
            return "";
        }
    }

    private String extractContent(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            String content = root.path("choices").path(0).path("message").path("content").asText(null);
            return content != null ? content.trim() : "";
        } catch (Exception e) {
            log.warn("摘要服务响应解析失败: {}", e.getMessage());
            return "";
        }
    }
}
