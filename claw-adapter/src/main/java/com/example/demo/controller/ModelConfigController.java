package com.example.demo.controller;

import com.example.demo.agent.llm.ModelConfigStore;
import com.example.demo.desktop.DesktopBindService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 桌面模型配置：读取 + 更新（持久化到用户级 JSON 文件）。
 */
@RestController
@RequestMapping("/api/desktop/settings")
public class ModelConfigController {

    private final DesktopBindService bindService;
    private final ModelConfigStore configStore;

    @Value("${llm.text.model:}") private String defaultTextModel;
    @Value("${llm.text.api.url:}") private String defaultTextApiUrl;
    @Value("${llm.text.enable-thinking:false}") private boolean defaultTextThinking;
    @Value("${llm.vision.model:}") private String defaultVisionModel;
    @Value("${llm.vision.api.url:}") private String defaultVisionApiUrl;
    @Value("${llm.vision.enable-thinking:false}") private boolean defaultVisionThinking;

    public ModelConfigController(DesktopBindService bindService, ModelConfigStore configStore) {
        this.bindService = bindService;
        this.configStore = configStore;
    }

    /** 读取有效配置（用户偏好优先，fallback 到 application.properties）。 */
    @GetMapping("/model")
    public ResponseEntity<?> model(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();

        String uid = userId.get();
        Map<String, Object> config = new LinkedHashMap<>();

        Map<String, Object> text = new LinkedHashMap<>();
        text.put("model", effective(uid, "text.model", defaultTextModel));
        text.put("apiUrl", effective(uid, "text.api.url", defaultTextApiUrl));
        text.put("enableThinking", effectiveBool(uid, "text.enable-thinking", defaultTextThinking));
        text.put("hasApiKey", !effective(uid, "text.api.key", "").isBlank());
        config.put("text", text);

        Map<String, Object> vision = new LinkedHashMap<>();
        vision.put("model", effective(uid, "vision.model", defaultVisionModel));
        vision.put("apiUrl", effective(uid, "vision.api.url", defaultVisionApiUrl));
        vision.put("enableThinking", effectiveBool(uid, "vision.enable-thinking", defaultVisionThinking));
        vision.put("hasApiKey", !effective(uid, "vision.api.key", "").isBlank());
        config.put("vision", vision);

        config.put("version", "0.1.0");

        return ResponseEntity.ok(config);
    }

    /** 更新用户模型偏好。 */
    @PutMapping("/model")
    public ResponseEntity<?> update(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody Map<String, Object> body) {
        Optional<String> userId = resolveUser(authorization);
        if (userId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();

        @SuppressWarnings("unchecked")
        Map<String, Object> text = (Map<String, Object>) body.getOrDefault("text", Map.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> vision = (Map<String, Object>) body.getOrDefault("vision", Map.of());

        ModelConfigStore.ModelPrefs prefs = new ModelConfigStore.ModelPrefs(
                stringOrNull(text.get("model")),
                stringOrNull(text.get("apiUrl")),
                boolOrNull(text.get("enableThinking")),
                stringOrNull(text.get("apiKey")),
                stringOrNull(vision.get("model")),
                stringOrNull(vision.get("apiUrl")),
                boolOrNull(vision.get("enableThinking")),
                stringOrNull(vision.get("apiKey")));

        configStore.put(userId.get(), prefs);
        return ResponseEntity.ok(Map.of("saved", true));
    }

    private String effective(String userId, String key, String defaultValue) {
        return configStore.getOrDefault(userId, key, maskIfBlank(defaultValue));
    }

    private boolean effectiveBool(String userId, String key, boolean defaultValue) {
        return configStore.getOrDefault(userId, key, defaultValue);
    }

    private static String stringOrNull(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static Boolean boolOrNull(Object v) {
        if (v instanceof Boolean b) return b;
        if (v == null) return null;
        return Boolean.valueOf(v.toString());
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
