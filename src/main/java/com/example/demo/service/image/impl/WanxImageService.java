package com.example.demo.service.image.impl;

import com.example.demo.service.image.GenerationResult;
import com.example.demo.service.image.ImageGenerationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 通义万相生图——阿里云 DashScope 异步 API + 轮询 + 下载。
 */
@Slf4j
@Service
public class WanxImageService implements ImageGenerationService {

    private static final String SUBMIT_URL =
            "https://dashscope.aliyuncs.com/api/v1/services/aigc/text2image/image-synthesis";
    private static final String TASK_URL =
            "https://dashscope.aliyuncs.com/api/v1/tasks/";

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final String dashscopeKey;
    private final String visionKey;
    private final String model;
    private final String size;
    private final int maxPollAttempts;
    private final long pollIntervalMs;

    @Autowired
    public WanxImageService(
            ObjectMapper objectMapper,
            @Value("${dashscope.api.key:}") String dashscopeKey,
            @Value("${llm.vision.api.key:}") String visionKey,
            @Value("${wanx.model:wanx2.0-t2i-turbo}") String model,
            @Value("${wanx.size:1024*1024}") String size,
            @Value("${wanx.poll.max-attempts:30}") int maxPollAttempts,
            @Value("${wanx.poll.interval:2s}") java.time.Duration pollInterval,
            @Value("${wanx.http.connect-timeout:PT5S}") java.time.Duration connectTimeout,
            @Value("${wanx.http.read-timeout:PT15S}") java.time.Duration readTimeout) {
        this(objectMapper, dashscopeKey, visionKey, model, size,
                maxPollAttempts, pollInterval.toMillis(),
                createRestTemplate(connectTimeout, readTimeout));
    }

    WanxImageService(
            ObjectMapper objectMapper,
            String dashscopeKey,
            String visionKey,
            String model,
            String size,
            int maxPollAttempts,
            long pollIntervalMs,
            RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.dashscopeKey = dashscopeKey;
        this.visionKey = visionKey;
        this.model = model;
        this.size = size;
        this.maxPollAttempts = maxPollAttempts;
        this.pollIntervalMs = pollIntervalMs;
        this.restTemplate = restTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GenerationResult generate(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return GenerationResult.failure("请输入图片描述");
        }

        String apiKey = resolveApiKey();
        if (apiKey.isBlank()) {
            return GenerationResult.failure("AI 生图未配置，请设置 DASHSCOPE_API_KEY 或 llm.vision.api.key");
        }

        String normalizedPrompt = prompt.trim();
        log.info("AI 生图提交: {}, 模型: {}", normalizedPrompt, model);
        return generateBlocking(apiKey, normalizedPrompt);
    }

    private GenerationResult generateBlocking(String apiKey, String prompt) {
        try {
            String taskId = submitTask(apiKey, prompt);
            if (taskId == null) {
                return GenerationResult.failure("提交生图任务失败");
            }
            log.info("生图任务已提交, taskId={}", taskId);

            List<String> urls = pollUntilDone(apiKey, taskId);
            if (urls == null) {
                return GenerationResult.failure("生图超时，请稍后重试");
            }
            if (urls.isEmpty()) {
                return GenerationResult.failure("生图失败");
            }

            List<byte[]> bytes = downloadImages(urls);
            if (bytes.isEmpty()) {
                return GenerationResult.failure("图片生成成功但下载失败，请稍后重试");
            }
            log.info("生图完成: {} 张", bytes.size());
            return GenerationResult.success(bytes);

        } catch (Exception e) {
            log.error("生图失败: {}", e.getClass().getSimpleName());
            return GenerationResult.failure("生图服务暂时不可用，请稍后重试");
        }
    }

    private String submitTask(String apiKey, String prompt) throws Exception {
        Map<String, Object> body = Map.of(
                "model", model,
                "input", Map.of("prompt", prompt),
                "parameters", Map.of("size", size, "n", 1));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);
        headers.set("X-DashScope-Async", "enable");

        long started = System.nanoTime();
        ResponseEntity<String> response;
        try {
            response = restTemplate.postForEntity(
                    SUBMIT_URL, new HttpEntity<>(body, headers), String.class);
        } finally {
            log.info("LATENCY stage=wanx_submit wanxSubmitMs={}",
                    (System.nanoTime() - started) / 1_000_000);
        }

        JsonNode root = objectMapper.readTree(response.getBody());
        String taskId = root.path("output").path("task_id").asText();
        if (!taskId.isBlank()) {
            return taskId;
        }
        String err = root.path("message").asText("未知错误");
        log.warn("提交生图失败: {}", err);
        return null;
    }

    private List<String> pollUntilDone(String apiKey, String taskId) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(apiKey);

        for (int i = 0; i < maxPollAttempts; i++) {
            Thread.sleep(pollIntervalMs);

            long started = System.nanoTime();
            ResponseEntity<String> response;
            try {
                response = restTemplate.exchange(
                        TASK_URL + taskId,
                        HttpMethod.GET,
                        new HttpEntity<>(headers),
                        String.class);
            } finally {
                log.info("LATENCY stage=wanx_poll wanxPollMs={}",
                        (System.nanoTime() - started) / 1_000_000);
            }

            JsonNode root = objectMapper.readTree(response.getBody());
            String status = root.path("output").path("task_status").asText();

            if ("SUCCEEDED".equals(status)) {
                List<String> urls = new ArrayList<>();
                for (JsonNode item : root.path("output").path("results")) {
                    String url = item.path("url").asText();
                    if (!url.isBlank()) {
                        urls.add(url);
                    }
                }
                return urls;
            }
            if ("FAILED".equals(status)) {
                String err = root.path("output").path("message").asText("未知错误");
                log.warn("生图任务失败: {}", err);
                return List.of();
            }
        }
        return null;
    }

    private List<byte[]> downloadImages(List<String> urls) {
        List<byte[]> images = new ArrayList<>();
        for (String url : urls) {
            try {
                images.add(URI.create(url).toURL().openStream().readAllBytes());
            } catch (Exception e) {
                log.error("下载生图失败: {}", e.getMessage());
            }
        }
        return images;
    }

    private String resolveApiKey() {
        return dashscopeKey == null || dashscopeKey.isBlank() ? visionKey : dashscopeKey;
    }

    private static RestTemplate createRestTemplate(
            java.time.Duration connectTimeout, java.time.Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }
}
