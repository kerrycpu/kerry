package com.example.demo.service.search.impl;

import com.example.demo.service.search.ImageBytesOutcome;
import com.example.demo.service.search.SearchOutcome;
import com.example.demo.service.search.SearchResult;
import com.example.demo.service.search.SearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Serper.dev 搜索实现——网页搜索与图片搜索下载。
 */
@Slf4j
@Service
public class SerperSearchService implements SearchService {

    private static final String SEARCH_URL = "https://google.serper.dev/search";
    private static final String IMAGES_URL = "https://google.serper.dev/images";

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final RestTemplate restTemplate;
    private final int maxImageBytes;

    @Autowired
    public SerperSearchService(
            ObjectMapper objectMapper,
            @Value("${serper.api.key:}") String apiKey,
            @Value("${search.http.connect-timeout:PT3S}") java.time.Duration connectTimeout,
            @Value("${search.http.read-timeout:PT5S}") java.time.Duration readTimeout,
            @Value("${search.image.max-bytes:5242880}") int maxImageBytes) {
        this(objectMapper, apiKey, maxImageBytes,
                createRestTemplate(connectTimeout, readTimeout));
    }

    SerperSearchService(
            ObjectMapper objectMapper, String apiKey, int maxImageBytes, RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.maxImageBytes = maxImageBytes;
        this.restTemplate = restTemplate;
    }

    @Override
    public SearchOutcome search(String query) {
        if (query == null || query.isBlank()) {
            log.warn("搜索失败：关键词为空");
            return SearchOutcome.failure("错误：请输入搜索关键词");
        }
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("Serper API Key 未配置");
            return SearchOutcome.failure("错误：联网搜索未配置，请设置 SERPER_API_KEY");
        }

        String normalizedQuery = query.trim();
        log.info("联网搜索：{}", normalizedQuery);

        try {
            HttpHeaders headers = authHeaders();
            Map<String, String> body = Map.of("q", normalizedQuery);
            HttpEntity<Map<String, String>> request = new HttpEntity<>(body, headers);

            long httpStarted = System.nanoTime();
            ResponseEntity<String> response;
            try {
                response = restTemplate.postForEntity(SEARCH_URL, request, String.class);
            } finally {
                log.info("LATENCY stage=search_http searchHttpMs={}",
                        (System.nanoTime() - httpStarted) / 1_000_000);
            }
            return parseWebResults(response.getBody());

        } catch (Exception e) {
            log.error("搜索失败：{}", e.getClass().getSimpleName());
            return SearchOutcome.failure("错误：联网搜索暂时不可用，请稍后重试");
        }
    }

    @Override
    public ImageBytesOutcome searchAndDownloadImages(String query, int maxResults) {
        if (query == null || query.isBlank()) {
            return ImageBytesOutcome.failure("请输入图片搜索关键词");
        }
        if (apiKey == null || apiKey.isBlank()) {
            return ImageBytesOutcome.failure("图片搜索未配置，请设置 SERPER_API_KEY");
        }
        if (maxResults < 1) {
            return ImageBytesOutcome.failure("图片搜索参数无效");
        }

        String normalizedQuery = query.trim();
        log.info("图片搜索：{}", normalizedQuery);

        try {
            HttpHeaders headers = authHeaders();
            HttpEntity<Map<String, String>> request =
                    new HttpEntity<>(Map.of("q", normalizedQuery), headers);

            long httpStarted = System.nanoTime();
            ResponseEntity<String> response;
            try {
                response = restTemplate.postForEntity(IMAGES_URL, request, String.class);
            } finally {
                log.info("LATENCY stage=image_search_http imageSearchHttpMs={}",
                        (System.nanoTime() - httpStarted) / 1_000_000);
            }

            SearchOutcome urlOutcome = parseImageResults(response.getBody());
            if (!urlOutcome.ok()) {
                return ImageBytesOutcome.failure(urlOutcome.errorMessage());
            }
            if (urlOutcome.results().isEmpty()) {
                return ImageBytesOutcome.success(List.of());
            }

            List<byte[]> images = new ArrayList<>();
            int limit = Math.min(urlOutcome.results().size(), maxResults);
            for (int i = 0; i < limit; i++) {
                byte[] bytes = downloadImage(urlOutcome.results().get(i).url());
                if (bytes != null) {
                    images.add(bytes);
                }
            }
            if (images.isEmpty()) {
                return ImageBytesOutcome.failure("图片搜索成功但下载失败，请稍后重试");
            }
            return ImageBytesOutcome.success(images);

        } catch (Exception e) {
            log.error("图片搜索失败：{}", e.getClass().getSimpleName());
            return ImageBytesOutcome.failure("图片搜索暂时不可用，请稍后重试");
        }
    }

    private HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-API-KEY", apiKey);
        return headers;
    }

    private byte[] downloadImage(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        long started = System.nanoTime();
        try {
            byte[] body = restTemplate.getForObject(url, byte[].class);
            if (body == null || body.length == 0) {
                return null;
            }
            if (body.length > maxImageBytes) {
                log.warn("图片过大已跳过：{}KB > {}KB", body.length / 1024, maxImageBytes / 1024);
                return null;
            }
            return body;
        } catch (Exception e) {
            log.error("下载图片失败: {}", e.getMessage());
            return null;
        } finally {
            log.info("LATENCY stage=image_download imageDownloadMs={}",
                    (System.nanoTime() - started) / 1_000_000);
        }
    }

    private SearchOutcome parseImageResults(String json) {
        if (json == null || json.isBlank()) {
            return SearchOutcome.failure("错误：图片搜索返回空响应");
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode images = root.path("images");
            if (!images.isArray()) {
                return SearchOutcome.success(Collections.emptyList());
            }

            List<SearchResult> results = new ArrayList<>();
            for (JsonNode img : images) {
                String url = img.path("imageUrl").asText("");
                if (!url.isBlank()) {
                    results.add(new SearchResult(img.path("title").asText(""), "", url));
                }
            }
            log.info("图片搜索完成：{} 条结果", results.size());
            return SearchOutcome.success(results);
        } catch (Exception e) {
            log.error("解析图片搜索结果失败：{}", e.getMessage());
            return SearchOutcome.failure("错误：图片搜索结果解析失败");
        }
    }

    private SearchOutcome parseWebResults(String json) {
        if (json == null || json.isBlank()) {
            return SearchOutcome.failure("错误：搜索服务返回空响应");
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode organic = root.path("organic");
            if (!organic.isArray()) {
                return SearchOutcome.success(Collections.emptyList());
            }

            List<SearchResult> results = new ArrayList<>();
            for (JsonNode item : organic) {
                results.add(new SearchResult(
                        item.path("title").asText(""),
                        item.path("snippet").asText(""),
                        item.path("link").asText("")));
            }
            log.info("搜索完成：{} 条结果", results.size());
            return SearchOutcome.success(results);
        } catch (Exception e) {
            log.error("解析搜索结果失败：{}", e.getMessage());
            return SearchOutcome.failure("错误：搜索结果解析失败");
        }
    }

    private static RestTemplate createRestTemplate(
            java.time.Duration connectTimeout, java.time.Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }
}
