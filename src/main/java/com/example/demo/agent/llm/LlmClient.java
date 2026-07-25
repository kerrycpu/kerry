package com.example.demo.agent.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
/**
 * LLM HTTP 客户端：封装所有对模型 API 的 HTTP 调用。
 * 支持纯文本和多模态请求，文本/视觉模型可独立配置不同 API。
 * 请求体带 tools 数组（标准 Function Calling），返回 LlmResponse。
 */
public class LlmClient {

    @Value("${llm.text.api.key:}") private String textApiKey;
    @Value("${llm.text.api.url:https://api.deepseek.com/chat/completions}") private String textApiUrl;
    @Value("${llm.text.model:deepseek-chat}") private String textModel;
    @Value("${llm.text.enable-thinking:false}") private boolean textEnableThinking;
    @Value("${llm.vision.api.key:}") private String visionApiKey;
    @Value("${llm.vision.api.url:https://api.deepseek.com/chat/completions}") private String visionApiUrl;
    @Value("${llm.vision.model:deepseek-chat}") private String visionModel;
    @Value("${llm.vision.enable-thinking:false}") private boolean visionEnableThinking;

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    public LlmClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public LlmResponse call(String prompt) { return call(prompt, null, null); }
    public LlmResponse call(String prompt, byte[] imageBytes) { return call(prompt, imageBytes, null); }

    /** LlmService → 此方法 → 组装 HTTP 请求体（含 tools 数组）→ POST API → 返回 LlmResponse */
    public LlmResponse call(String prompt, byte[] imageBytes, List<Map<String, Object>> tools) {
        long started = System.nanoTime();
        boolean v = imageBytes != null;
        String key = v ? visionApiKey : textApiKey;
        String url = v ? visionApiUrl : textApiUrl;
        String model = v ? visionModel : textModel;
        boolean think = v ? visionEnableThinking : textEnableThinking;

        try {
            if (key.isBlank()) throw new IllegalStateException(v ? "未配置视觉模型" : "未配置文本模型");

            Map<String, Object> body = v
                    ? buildMultimodal(model, prompt, imageBytes, tools, think)
                    : buildText(model, prompt, tools, think);

            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            h.set("Authorization", "Bearer " + key);
            ResponseEntity<String> r = restTemplate.postForEntity(url, new HttpEntity<>(body, h), String.class);
            return parse(r.getBody());
        } finally {
            log.info("LATENCY stage=llm_http model={} vision={} llmHttpMs={}",
                    model, v, elapsed(started));
        }
    }

    private Map<String, Object> buildText(String model, String prompt, List<Map<String, Object>> tools, boolean think) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        if (tools != null && !tools.isEmpty()) body.put("tools", tools);
        if (model != null && model.toLowerCase(Locale.ROOT).startsWith("qwen")) body.put("enable_thinking", think);
        return body;
    }

    private Map<String, Object> buildMultimodal(String model, String prompt, byte[] img, List<Map<String, Object>> tools, boolean think) {
        String b64 = Base64.getEncoder().encodeToString(img);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                Map.of("type", "text", "text", prompt),
                Map.of("type", "image_url", "image_url", Map.of("url", "data:image/jpeg;base64," + b64))))));
        if (tools != null && !tools.isEmpty()) body.put("tools", tools);
        if (model != null && model.toLowerCase(Locale.ROOT).startsWith("qwen")) body.put("enable_thinking", think);
        return body;
    }

    private LlmResponse parse(String json) {
        if (json == null || json.isBlank()) throw new IllegalStateException("LLM 返回空响应");
        JsonNode root = objectMapper.readTree(json);
        JsonNode err = root.path("error");
        if (!err.isMissingNode()) throw new IllegalStateException("LLM错误: " + err.path("message").asText());

        JsonNode msg = root.path("choices").path(0).path("message");
        JsonNode tcs = msg.path("tool_calls");
        if (tcs.isArray() && !tcs.isEmpty()) {
            List<LlmResponse.ToolCall> list = new ArrayList<>();
            for (JsonNode tc : tcs) {
                JsonNode fn = tc.path("function");
                list.add(new LlmResponse.ToolCall(tc.path("id").asText(), fn.path("name").asText(), fn.path("arguments").asText()));
            }
            return LlmResponse.toolCalls(list);
        }
        String c = msg.path("content").asText(null);
        if (c == null || c.isBlank()) throw new IllegalStateException("LLM 响应无 content 也无 tool_calls");
        return LlmResponse.text(c);
    }

    private long elapsed(long s) { return (System.nanoTime() - s) / 1_000_000; }

    public record LlmResponse(String content, List<ToolCall> toolCalls) {
        public record ToolCall(String id, String name, String arguments) {}
        public static LlmResponse text(String c) { return new LlmResponse(c, List.of()); }
        public static LlmResponse toolCalls(List<ToolCall> calls) { return new LlmResponse(null, calls); }
        public boolean hasToolCalls() { return !toolCalls.isEmpty(); }
    }
}
