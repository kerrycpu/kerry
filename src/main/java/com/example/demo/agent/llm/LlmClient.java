package com.example.demo.agent.llm;

import lombok.RequiredArgsConstructor;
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

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * LLM API 客户端——纯 HTTP 通信，支持纯文本和多模态（图片）。
 *
 * <p>文本模型和视觉模型独立配置，可分别使用不同 API 端点。
 * Qwen 模型自动传 {@code enable_thinking=false} 跳过深度思考以降低延迟。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmClient {

    @Value("${llm.text.api.key:}")
    private String textApiKey;

    @Value("${llm.text.api.url:https://api.deepseek.com/chat/completions}")
    private String textApiUrl;

    @Value("${llm.text.model:deepseek-chat}")
    private String textModel;

    @Value("${llm.text.enable-thinking:false}")
    private boolean textEnableThinking;

    @Value("${llm.vision.api.key:}")
    private String visionApiKey;

    @Value("${llm.vision.api.url:https://api.deepseek.com/chat/completions}")
    private String visionApiUrl;

    @Value("${llm.vision.model:deepseek-chat}")
    private String visionModel;

    @Value("${llm.vision.enable-thinking:false}")
    private boolean visionEnableThinking;

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * 纯文本调用。
     *
     * @param prompt 提示词
     * @return LLM 回复正文
     */
    public String call(String prompt) {
        return call(prompt, null);
    }

    /**
     * 多模态调用：文字 + 可选图片。
     *
     * @param prompt     提示词
     * @param imageBytes 图片数据（{@code null} 为纯文本）
     * @return LLM 回复正文
     */
    public String call(String prompt, byte[] imageBytes) {
        long started = System.nanoTime();
        boolean visionRequest = imageBytes != null;
        String apiKey = visionRequest ? visionApiKey : textApiKey;
        String apiUrl = visionRequest ? visionApiUrl : textApiUrl;
        String model = visionRequest ? visionModel : textModel;
        boolean enableThinking = visionRequest ? visionEnableThinking : textEnableThinking;

        try {
            if (apiKey == null || apiKey.isBlank()) {
                throw new IllegalStateException(
                        visionRequest ? "未配置视觉模型 API Key" : "未配置文本模型 API Key");
            }

            Map<String, Object> requestBody = visionRequest
                    ? buildMultimodalBody(model, prompt, imageBytes, enableThinking)
                    : buildTextBody(model, prompt, enableThinking);

            log.debug("LLM 请求: model={}, 有图片={}, 思考模式={}",
                    model, visionRequest, enableThinking);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);
            ResponseEntity<String> response = restTemplate.postForEntity(apiUrl, request, String.class);

            return extractContent(response.getBody());
        } finally {
            log.info("LATENCY stage=llm_http model={} vision={} llmHttpMs={}",
                    model, visionRequest, elapsedMillis(started));
        }
    }

    private Map<String, Object> buildTextBody(
            String model, String prompt, boolean enableThinking) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        addProviderOptions(body, model, enableThinking);
        return body;
    }

    private Map<String, Object> buildMultimodalBody(
            String model, String prompt, byte[] imageBytes, boolean enableThinking) {
        String base64 = Base64.getEncoder().encodeToString(imageBytes);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        Map<String, Object> textPart = new LinkedHashMap<>();
        textPart.put("type", "text");
        textPart.put("text", prompt);

        Map<String, Object> imageUrlInner = new LinkedHashMap<>();
        imageUrlInner.put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(imageBytes));

        Map<String, Object> imageUrlOuter = new LinkedHashMap<>();
        imageUrlOuter.put("image_url", imageUrlInner);

        Map<String, Object> imagePart = new LinkedHashMap<>();
        imagePart.put("type", "image_url");
        imagePart.putAll(imageUrlOuter);

        List<Object> content = List.of(textPart, imagePart);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", content);

        body.put("messages", List.of(message));
        addProviderOptions(body, model, enableThinking);
        return body;
    }
    private void addProviderOptions(
            Map<String, Object> body, String model, boolean enableThinking) {
        if (model != null && model.toLowerCase(Locale.ROOT).startsWith("qwen")) {
            body.put("enable_thinking", enableThinking);
        }
    }

    /** 从 API JSON 响应中提取 {@code choices[0].message.content} */
    private String extractContent(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("LLM 返回了空响应");
        }
        JsonNode root = objectMapper.readTree(json);
        JsonNode error = root.path("error");
        if (!error.isMissingNode() && !error.isNull()) {
            throw new IllegalStateException(
                    "LLM API 错误: " + error.path("message").asText("未知错误"));
        }
        JsonNode content = root.path("choices").path(0).path("message").path("content");
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new IllegalStateException("LLM 响应中缺少有效的 choices[0].message.content");
        }
        return content.asText();
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

}
