package com.example.demo.agent.llm;

import tools.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户级别模型偏好设置（JSON 文件持久化）。
 *
 * <p>LLM 客户端优先读取此存储中的用户配置，未配置的项回退到 application.properties。</p>
 */
@Slf4j
@Component
public class ModelConfigStore {

    private final Path storeFile;
    private final ObjectMapper objectMapper;
    private final Map<String, ModelPrefs> cache = new ConcurrentHashMap<>();

    public ModelConfigStore(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.storeFile = Path.of("data", "model-preferences.json");
        loadFromDisk();
    }

    /** 单用户模型偏好。 */
    public record ModelPrefs(
            String textModel,
            String textApiUrl,
            Boolean textEnableThinking,
            String textApiKey,
            String visionModel,
            String visionApiUrl,
            Boolean visionEnableThinking,
            String visionApiKey) {

        public static ModelPrefs empty() {
            return new ModelPrefs(null, null, null, null, null, null, null, null);
        }
    }

    /** 读取用户偏好，无保存记录时返回 empty。 */
    public Optional<ModelPrefs> get(String userId) {
        return Optional.ofNullable(cache.get(userId));
    }

    /** 合并写入：传入字段非 null 时覆盖，null 时保留原值（或默认值）。 */
    public void put(String userId, ModelPrefs update) {
        ModelPrefs existing = cache.getOrDefault(userId, ModelPrefs.empty());
        ModelPrefs merged = new ModelPrefs(
                update.textModel != null ? update.textModel : existing.textModel,
                update.textApiUrl != null ? update.textApiUrl : existing.textApiUrl,
                update.textEnableThinking != null ? update.textEnableThinking : existing.textEnableThinking,
                update.textApiKey != null ? update.textApiKey : existing.textApiKey,
                update.visionModel != null ? update.visionModel : existing.visionModel,
                update.visionApiUrl != null ? update.visionApiUrl : existing.visionApiUrl,
                update.visionEnableThinking != null ? update.visionEnableThinking : existing.visionEnableThinking,
                update.visionApiKey != null ? update.visionApiKey : existing.visionApiKey);
        cache.put(userId, merged);
        persist();
    }

    /** 获取字符串配置（优先用户值，fallback 到 properties 默认值）。 */
    public String getOrDefault(String userId, String key, String defaultValue) {
        ModelPrefs prefs = cache.get(userId);
        if (prefs == null) return defaultValue;
        return switch (key) {
            case "text.model" -> prefs.textModel != null ? prefs.textModel : defaultValue;
            case "text.api.url" -> prefs.textApiUrl != null ? prefs.textApiUrl : defaultValue;
            case "text.api.key" -> prefs.textApiKey != null ? prefs.textApiKey : defaultValue;
            case "vision.model" -> prefs.visionModel != null ? prefs.visionModel : defaultValue;
            case "vision.api.url" -> prefs.visionApiUrl != null ? prefs.visionApiUrl : defaultValue;
            case "vision.api.key" -> prefs.visionApiKey != null ? prefs.visionApiKey : defaultValue;
            default -> defaultValue;
        };
    }

    public boolean getOrDefault(String userId, String key, boolean defaultValue) {
        ModelPrefs prefs = cache.get(userId);
        if (prefs == null) return defaultValue;
        return switch (key) {
            case "text.enable-thinking" -> prefs.textEnableThinking != null ? prefs.textEnableThinking : defaultValue;
            case "vision.enable-thinking" -> prefs.visionEnableThinking != null ? prefs.visionEnableThinking : defaultValue;
            default -> defaultValue;
        };
    }

    @SuppressWarnings("unchecked")
    private void loadFromDisk() {
        if (!Files.isRegularFile(storeFile)) return;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Object>> all = objectMapper.readValue(storeFile.toFile(), Map.class);
            if (all != null) {
                for (var entry : all.entrySet()) {
                    Map<String, Object> v = entry.getValue();
                    cache.put(entry.getKey(), new ModelPrefs(
                            (String) v.get("textModel"),
                            (String) v.get("textApiUrl"),
                            v.get("textEnableThinking") instanceof Boolean b ? b : null,
                            (String) v.get("textApiKey"),
                            (String) v.get("visionModel"),
                            (String) v.get("visionApiUrl"),
                            v.get("visionEnableThinking") instanceof Boolean b ? b : null,
                            (String) v.get("visionApiKey")));
                }
                log.info("已加载 {} 个用户的模型偏好", cache.size());
            }
        } catch (Exception e) {
            log.warn("加载模型偏好失败: {}", e.getMessage());
        }
    }

    private void persist() {
        try {
            Files.createDirectories(storeFile.getParent());
            Map<String, Object> all = new HashMap<>();
            cache.forEach((userId, prefs) -> {
                Map<String, Object> v = new HashMap<>();
                if (prefs.textModel != null) v.put("textModel", prefs.textModel);
                if (prefs.textApiUrl != null) v.put("textApiUrl", prefs.textApiUrl);
                if (prefs.textApiKey != null) v.put("textApiKey", prefs.textApiKey);
                if (prefs.textEnableThinking != null) v.put("textEnableThinking", prefs.textEnableThinking);
                if (prefs.visionModel != null) v.put("visionModel", prefs.visionModel);
                if (prefs.visionApiUrl != null) v.put("visionApiUrl", prefs.visionApiUrl);
                if (prefs.visionApiKey != null) v.put("visionApiKey", prefs.visionApiKey);
                if (prefs.visionEnableThinking != null) v.put("visionEnableThinking", prefs.visionEnableThinking);
                if (!v.isEmpty()) all.put(userId, v);
            });
            if (all.isEmpty()) {
                Files.deleteIfExists(storeFile);
            } else {
                objectMapper.writerWithDefaultPrettyPrinter().writeValue(storeFile.toFile(), all);
            }
        } catch (IOException e) {
            log.warn("持久化模型偏好失败: {}", e.getMessage());
        }
    }
}
