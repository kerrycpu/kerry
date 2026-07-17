package com.example.demo.agent.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;

/**
 * LLM API 客户端——只负责 HTTP 通信，支持纯文本和多模态（图片）
 */
@Slf4j
@Component
public class LlmClient {

    @Value("${llm.api.key:}")
    private String apiKey;

    @Value("${llm.api.url:https://api.deepseek.com/chat/completions}")
    private String apiUrl;

    @Value("${llm.model:deepseek-chat}")
    private String model;

    private final RestTemplate restTemplate = new RestTemplate();

    /** 纯文本调用 */
    public String call(String prompt) {
        return call(prompt, null);
    }

    /** 多模态调用：文字 + 可选图片 */
    public String call(String prompt, byte[] imageBytes) {
        String requestBody = imageBytes != null
                ? buildMultimodalBody(prompt, imageBytes)
                : buildTextBody(prompt);

        log.debug("LLM 请求体长度: {}", requestBody.length());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey);

        HttpEntity<String> request = new HttpEntity<>(requestBody, headers);
        ResponseEntity<String> response = restTemplate.postForEntity(apiUrl, request, String.class);

        return extractContent(response.getBody());
    }

    /** 纯文本请求体 */
    private String buildTextBody(String prompt) {
        String escaped = escape(prompt);

        return "{"
                + "\"model\":\"" + model + "\","
                + "\"messages\":[{\"role\":\"user\",\"content\":\"" + escaped + "\"}]"
                + "}";
    }

    /** 多模态请求体：文字 + base64 图片 */
    private String buildMultimodalBody(String prompt, byte[] imageBytes) {
        String escapedPrompt = escape(prompt);
        String base64 = Base64.getEncoder().encodeToString(imageBytes);

        return "{"
                + "\"model\":\"" + model + "\","
                + "\"messages\":[{"
                + "\"role\":\"user\","
                + "\"content\":["
                + "{\"type\":\"text\",\"text\":\"" + escapedPrompt + "\"},"
                + "{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64," + base64 + "\"}}"
                + "]"
                + "}]"
                + "}";
    }

    private String escape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private String extractContent(String json) {
        int idx = json.indexOf("\"content\":\"");
        if (idx == -1) return "无法解析 AI 回复";
        idx += 11;

        int end = idx;
        while (end < json.length()) {
            end = json.indexOf("\"", end);
            if (end == -1) return "无法解析 AI 回复";
            if (end > 0 && json.charAt(end - 1) == '\\') {
                end++;
                continue;
            }
            break;
        }
        if (end == -1) return "无法解析 AI 回复";

        return json.substring(idx, end)
                .replace("\\n", "\n")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

}
