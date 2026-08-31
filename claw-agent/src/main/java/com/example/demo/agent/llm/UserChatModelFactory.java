package com.example.demo.agent.llm;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 按用户偏好构建 LangChain4j OpenAI 兼容 ChatModel，禁止进程级单例。
 *
 * <p>配置解析与 {@link LlmClient} 一致：优先 {@link ModelConfigStore}，再回退到
 * {@code llm.text.*} / {@code llm.vision.*} 默认值。</p>
 */
@Component
public class UserChatModelFactory {

    private final ModelConfigStore modelConfigStore;
    private final String textApiKey;
    private final String textApiUrl;
    private final String textModel;
    private final boolean textEnableThinking;
    private final String visionApiKey;
    private final String visionApiUrl;
    private final String visionModel;
    private final boolean visionEnableThinking;

    /**
     * 注入配置存储与文本/视觉模型默认值。
     *
     * @param modelConfigStore     用户级模型偏好
     * @param textApiKey           文本 API Key 默认值
     * @param textApiUrl           文本 chat/completions URL 默认值
     * @param textModel            文本模型名默认值
     * @param textEnableThinking   文本是否开启思考链默认值
     * @param visionApiKey         视觉 API Key 默认值
     * @param visionApiUrl         视觉 chat/completions URL 默认值
     * @param visionModel          视觉模型名默认值
     * @param visionEnableThinking 视觉是否开启思考链默认值
     */
    public UserChatModelFactory(
            ModelConfigStore modelConfigStore,
            @Value("${llm.text.api.key:}") String textApiKey,
            @Value("${llm.text.api.url:https://api.deepseek.com/chat/completions}") String textApiUrl,
            @Value("${llm.text.model:deepseek-v4-flash}") String textModel,
            @Value("${llm.text.enable-thinking:false}") boolean textEnableThinking,
            @Value("${llm.vision.api.key:}") String visionApiKey,
            @Value("${llm.vision.api.url:https://api.deepseek.com/chat/completions}") String visionApiUrl,
            @Value("${llm.vision.model:deepseek-chat}") String visionModel,
            @Value("${llm.vision.enable-thinking:false}") boolean visionEnableThinking) {
        this.modelConfigStore = modelConfigStore;
        this.textApiKey = textApiKey;
        this.textApiUrl = textApiUrl;
        this.textModel = textModel;
        this.textEnableThinking = textEnableThinking;
        this.visionApiKey = visionApiKey;
        this.visionApiUrl = visionApiUrl;
        this.visionModel = visionModel;
        this.visionEnableThinking = visionEnableThinking;
    }

    /**
     * 将完整 chat/completions URL 转为 LangChain4j {@code baseUrl}（去掉后缀并保证末尾 /）。
     *
     * @param chatCompletionsUrl 完整 completions 路径或已是 base；null/空白时回退 DeepSeek 根
     * @return 规范化后的 baseUrl
     */
    public static String toBaseUrl(String chatCompletionsUrl) {
        if (chatCompletionsUrl == null || chatCompletionsUrl.isBlank()) {
            return "https://api.deepseek.com/";
        }
        String u = chatCompletionsUrl.trim();
        if (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        if (u.endsWith("/chat/completions")) {
            u = u.substring(0, u.length() - "/chat/completions".length());
        }
        if (!u.endsWith("/")) {
            u = u + "/";
        }
        return u;
    }

    /**
     * 按用户构建非流式 ChatModel。
     *
     * @param userId 用户 ID；null 时仅用 properties 默认
     * @param vision true 用视觉配置，false 用文本配置
     * @return OpenAI 兼容 ChatModel
     * @throws IllegalStateException API Key 未配置时
     */
    public ChatModel chatModel(String userId, boolean vision) {
        boolean think = resolveThink(userId, vision);
        return OpenAiChatModel.builder()
                .apiKey(resolveKey(userId, vision))
                .baseUrl(toBaseUrl(resolveUrl(userId, vision)))
                .modelName(resolveModel(userId, vision))
                .timeout(Duration.ofMinutes(5))
                .returnThinking(think)
                .sendThinking(think)
                .build();
    }

    /**
     * 按用户构建流式 StreamingChatModel。
     *
     * @param userId 用户 ID；null 时仅用 properties 默认
     * @param vision true 用视觉配置，false 用文本配置
     * @return OpenAI 兼容 StreamingChatModel
     * @throws IllegalStateException API Key 未配置时
     */
    public StreamingChatModel streamingChatModel(String userId, boolean vision) {
        boolean think = resolveThink(userId, vision);
        return OpenAiStreamingChatModel.builder()
                .apiKey(resolveKey(userId, vision))
                .baseUrl(toBaseUrl(resolveUrl(userId, vision)))
                .modelName(resolveModel(userId, vision))
                .timeout(Duration.ofMinutes(5))
                .returnThinking(think)
                .sendThinking(think)
                .build();
    }

    private String resolveKey(String userId, boolean vision) {
        String key = resolve(userId,
                vision ? "vision.api.key" : "text.api.key",
                vision ? visionApiKey : textApiKey);
        if (key == null || key.isBlank()) {
            throw new IllegalStateException(vision ? "未配置视觉模型" : "未配置文本模型");
        }
        return key;
    }

    private String resolveUrl(String userId, boolean vision) {
        return resolve(userId,
                vision ? "vision.api.url" : "text.api.url",
                vision ? visionApiUrl : textApiUrl);
    }

    private String resolveModel(String userId, boolean vision) {
        return resolve(userId,
                vision ? "vision.model" : "text.model",
                vision ? visionModel : textModel);
    }

    private boolean resolveThink(String userId, boolean vision) {
        return resolve(userId,
                vision ? "vision.enable-thinking" : "text.enable-thinking",
                vision ? visionEnableThinking : textEnableThinking);
    }

    private String resolve(String userId, String key, String defaultValue) {
        if (userId == null) {
            return defaultValue;
        }
        return modelConfigStore.getOrDefault(userId, key, defaultValue);
    }

    private boolean resolve(String userId, String key, boolean defaultValue) {
        if (userId == null) {
            return defaultValue;
        }
        return modelConfigStore.getOrDefault(userId, key, defaultValue);
    }
}
