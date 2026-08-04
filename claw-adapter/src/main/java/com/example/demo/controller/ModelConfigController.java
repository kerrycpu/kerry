package com.example.demo.controller;

import com.example.demo.desktop.DesktopBindService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面模型配置：只读展示当前 LLM 模型和 API 信息。
 */
@RestController
@RequestMapping("/api/desktop/settings")
public class ModelConfigController {

    private final DesktopBindService bindService;

    @Value("${llm.text.model:}") private String textModel;
    @Value("${llm.text.api.url:}") private String textApiUrl;
    @Value("${llm.text.enable-thinking:false}") private boolean textEnableThinking;
    @Value("${llm.vision.model:}") private String visionModel;
    @Value("${llm.vision.api.url:}") private String visionApiUrl;
    @Value("${llm.vision.enable-thinking:false}") private boolean visionEnableThinking;

    public ModelConfigController(DesktopBindService bindService) {
        this.bindService = bindService;
    }

    @GetMapping("/model")
    public ResponseEntity<?> model(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Map<String, Object> config = new LinkedHashMap<>();
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("model", maskIfBlank(textModel));
        text.put("apiUrl", maskIfBlank(textApiUrl));
        text.put("enableThinking", textEnableThinking);
        config.put("text", text);

        Map<String, Object> vision = new LinkedHashMap<>();
        vision.put("model", maskIfBlank(visionModel));
        vision.put("apiUrl", maskIfBlank(visionApiUrl));
        vision.put("enableThinking", visionEnableThinking);
        config.put("vision", vision);

        config.put("version", "0.1.0");
        config.put("springBootVersion", "4.1.0");
        config.put("langchain4jVersion", "1.0.0-beta2");

        return ResponseEntity.ok(config);
    }

    private static String maskIfBlank(String value) {
        return (value == null || value.isBlank()) ? "未配置" : value;
    }

    private Optional<String> resolveUser(String authorization) {
        return extractBearerToken(authorization).flatMap(bindService::resolveToken);
    }

    private static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }
}
