package com.example.demo.agent.memory.longterm;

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

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

/**
 * 文本 Embedding 服务（OpenAI 兼容 {@code /v1/embeddings}）。
 */
@Slf4j
@Component
public class EmbeddingService {

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();
    private final String apiKey;
    private final String apiUrl;
    private final String model;
    private final int dimensions;
    private final boolean enabled;

    /**
     * @param objectMapper JSON 解析器
     * @param apiKey       Embedding API Key；为空时禁用
     * @param apiUrl       Embedding API URL
     * @param model        模型名
     * @param dimensions   向量维度
     */
    public EmbeddingService(
            ObjectMapper objectMapper,
            @Value("${agent.memory.long-term.embedding.api.key:}") String apiKey,
            @Value("${agent.memory.long-term.embedding.api.url:https://api.openai.com/v1/embeddings}") String apiUrl,
            @Value("${agent.memory.long-term.embedding.model:text-embedding-3-small}") String model,
            @Value("${agent.memory.long-term.embedding.dimensions:1536}") int dimensions) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.apiUrl = apiUrl;
        this.model = model;
        this.dimensions = dimensions;
        this.enabled = apiKey != null && !apiKey.isBlank();
    }

    /**
     * 单元测试用：确定性哈希向量，不调用外部 API。
     *
     * @param dimensions 向量维度
     * @return 测试实例
     */
    public static EmbeddingService forTests(int dimensions) {
        return new EmbeddingService(null, "test", "", "test", dimensions) {
            @Override
            public Optional<float[]> embed(String text) {
                return Optional.of(hashEmbedding(text, dimensions));
            }
        };
    }

    /**
     * 将文本转为 embedding 向量。
     *
     * @param text 输入文本
     * @return 向量；API 未配置或失败时 empty
     */
    public Optional<float[]> embed(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        if (!enabled) {
            log.warn("Embedding API Key 未配置，跳过向量化");
            return Optional.empty();
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);
            var body = java.util.Map.of(
                    "model", model,
                    "input", text);
            ResponseEntity<String> response = restTemplate.postForEntity(
                    apiUrl, new HttpEntity<>(body, headers), String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            JsonNode embeddingNode = root.path("data").path(0).path("embedding");
            if (!embeddingNode.isArray()) {
                log.warn("Embedding 响应格式异常");
                return Optional.empty();
            }
            float[] vector = new float[embeddingNode.size()];
            for (int i = 0; i < embeddingNode.size(); i++) {
                vector[i] = (float) embeddingNode.get(i).asDouble();
            }
            return Optional.of(vector);
        } catch (Exception e) {
            log.error("Embedding 调用失败: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * @return 配置的向量维度
     */
    public int dimensions() {
        return dimensions;
    }

    private static float[] hashEmbedding(String text, int dimensions) {
        float[] vector = new float[dimensions];
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < bytes.length; i++) {
            vector[i % dimensions] += bytes[i];
        }
        double norm = 0;
        for (float v : vector) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }
}
