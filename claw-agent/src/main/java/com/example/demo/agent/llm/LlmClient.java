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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Slf4j
@Component
/**
 * LLM HTTP 客户端：封装所有对模型 API 的 HTTP 调用。
 * 支持纯文本和多模态请求，文本/视觉模型可独立配置不同 API。
 * 请求体带 tools 数组（标准 Function Calling），返回 LlmResponse。
 * {@link #streamCall} 走 OpenAI 兼容 SSE，边收边回调文本 delta。
 */
public class LlmClient {

    @Value("${llm.text.api.key:}") private String textApiKey;
    @Value("${llm.text.api.url:https://api.deepseek.com/chat/completions}") private String textApiUrl;
    @Value("${llm.text.model:deepseek-v4-flash}") private String textModel;
    @Value("${llm.text.enable-thinking:false}") private boolean textEnableThinking;
    @Value("${llm.vision.api.key:}") private String visionApiKey;
    @Value("${llm.vision.api.url:https://api.deepseek.com/chat/completions}") private String visionApiUrl;
    @Value("${llm.vision.model:deepseek-chat}") private String visionModel;
    @Value("${llm.vision.enable-thinking:false}") private boolean visionEnableThinking;

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();
    private final ModelConfigStore modelConfigStore;

    public LlmClient(ObjectMapper objectMapper, ModelConfigStore modelConfigStore) {
        this.objectMapper = objectMapper;
        this.modelConfigStore = modelConfigStore;
    }

    /**
     * 纯文本非流式调用。
     *
     * @param prompt 提示词
     * @return 模型响应
     */
    public LlmResponse call(String prompt) { return call(null, prompt, null, null); }

    /**
     * 可选带图的非流式调用。
     *
     * @param prompt     提示词
     * @param imageBytes 视觉输入；纯文本时 null
     * @return 模型响应
     */
    public LlmResponse call(String prompt, byte[] imageBytes) { return call(null, prompt, imageBytes, null); }

    /**
     * 可选带图与 tools 的非流式调用。
     *
     * @param prompt     提示词
     * @param imageBytes 视觉输入；纯文本时 null
     * @param tools      OpenAI tools；可为 null
     * @return 模型响应
     */
    public LlmResponse call(String prompt, byte[] imageBytes, List<Map<String, Object>> tools) {
        return call(null, prompt, imageBytes, tools);
    }

    /**
     * 标准非流式调用（尊重用户/配置的思考开关）。
     *
     * @param userId     用户 ID；可为 null
     * @param prompt     提示词
     * @param imageBytes 视觉输入；纯文本时 null
     * @param tools      OpenAI tools；可为 null
     * @return 模型响应
     */
    public LlmResponse call(String userId, String prompt, byte[] imageBytes, List<Map<String, Object>> tools) {
        boolean v = imageBytes != null;
        boolean think = resolve(userId, v ? "vision.enable-thinking" : "text.enable-thinking",
                v ? visionEnableThinking : textEnableThinking);
        return invoke(userId, prompt, imageBytes, tools, think, null);
    }

    /**
     * 结构化抽取调用：强制关闭思考链并限制输出长度，避免桌面流式请求被 Spring 异步超时打断。
     *
     * @param prompt    提示词
     * @param maxTokens 最大生成 token（含输出上限）
     * @return 模型响应
     */
    public LlmResponse callStructured(String prompt, int maxTokens) {
        return callStructured(prompt, maxTokens, null);
    }

    /**
     * 结构化抽取调用（可选附带页面图）：关闭思考链并限制输出长度。
     *
     * @param prompt     提示词
     * @param maxTokens  最大生成 token（含输出上限）
     * @param imageBytes 视觉输入；纯文本时 null
     * @return 模型响应
     */
    public LlmResponse callStructured(String prompt, int maxTokens, byte[] imageBytes) {
        return invoke(null, prompt, imageBytes, null, false, maxTokens);
    }

    private LlmResponse invoke(
            String userId,
            String prompt,
            byte[] imageBytes,
            List<Map<String, Object>> tools,
            boolean think,
            Integer maxTokens) {
        long started = System.nanoTime();
        boolean v = imageBytes != null;
        String key = resolve(userId, v ? "vision.api.key" : "text.api.key", v ? visionApiKey : textApiKey);
        String url = resolve(userId, v ? "vision.api.url" : "text.api.url", v ? visionApiUrl : textApiUrl);
        String model = resolve(userId, v ? "vision.model" : "text.model", v ? visionModel : textModel);

        try {
            if (key.isBlank()) throw new IllegalStateException(v ? "未配置视觉模型" : "未配置文本模型");

            Map<String, Object> body = v
                    ? buildMultimodal(model, prompt, imageBytes, tools, think)
                    : buildText(model, prompt, tools, think);
            if (maxTokens != null && maxTokens > 0) {
                body.put("max_tokens", maxTokens);
            }

            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            h.set("Authorization", "Bearer " + key);
            ResponseEntity<String> r = restTemplate.postForEntity(url, new HttpEntity<>(body, h), String.class);
            return parse(r.getBody());
        } finally {
            log.info("LATENCY stage=llm_http model={} vision={} think={} maxTokens={} llmHttpMs={}",
                    model, v, think, maxTokens, elapsed(started));
        }
    }

    /**
     * 流式调用：{@code stream=true}，文本 delta 经 {@code onDelta} 回调；工具调用仍聚合为完整结果。
     *
     * @param prompt   用户/系统拼好的 prompt
     * @param imageBytes 视觉输入；纯文本时 null
     * @param tools    OpenAI tools；可为 null
     * @param onDelta     正文增量回调；可为 null
     * @param onThinking  思考/推理增量回调；可为 null
     * @return 聚合后的完整响应
     */
    public LlmResponse streamCall(
            String prompt,
            byte[] imageBytes,
            List<Map<String, Object>> tools,
            Consumer<String> onDelta) {
        return streamCall(null, prompt, imageBytes, tools, onDelta, null);
    }

    /**
     * 流式调用（含思考增量，含 userId 以支持用户级模型偏好）。
     */
    public LlmResponse streamCall(
            String userId,
            String prompt,
            byte[] imageBytes,
            List<Map<String, Object>> tools,
            Consumer<String> onDelta,
            Consumer<String> onThinking) {
        long started = System.nanoTime();
        boolean v = imageBytes != null;
        String key = resolve(userId, v ? "vision.api.key" : "text.api.key", v ? visionApiKey : textApiKey);
        String url = resolve(userId, v ? "vision.api.url" : "text.api.url", v ? visionApiUrl : textApiUrl);
        String model = resolve(userId, v ? "vision.model" : "text.model", v ? visionModel : textModel);
        boolean think = resolve(userId, v ? "vision.enable-thinking" : "text.enable-thinking", v ? visionEnableThinking : textEnableThinking);

        try {
            if (key.isBlank()) throw new IllegalStateException(v ? "未配置视觉模型" : "未配置文本模型");

            Map<String, Object> body = v
                    ? buildMultimodal(model, prompt, imageBytes, tools, think)
                    : buildText(model, prompt, tools, think);
            body.put("stream", true);

            // 用 HttpURLConnection 边收边读 SSE；JDK HttpClient 在部分环境下会把响应当成整包，
            // 导致桌面端 delta 挤在同一时刻写出，观感像「一下子出来」。
            byte[] payload = objectMapper.writeValueAsBytes(body);
            HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(300_000);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setRequestProperty("Cache-Control", "no-cache");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }

            int status = conn.getResponseCode();
            InputStream raw = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
            if (raw == null) {
                throw new IllegalStateException("LLM HTTP " + status + "（无响应体）");
            }
            if (status < 200 || status >= 300) {
                String errBody = new String(raw.readAllBytes(), StandardCharsets.UTF_8);
                throw new IllegalStateException("LLM HTTP " + status + ": " + errBody);
            }

            AtomicLong firstDeltaAt = new AtomicLong(-1);
            Consumer<String> timedDelta = piece -> {
                if (firstDeltaAt.get() < 0) {
                    firstDeltaAt.set(System.nanoTime());
                    log.info("LATENCY stage=llm_stream_first_delta firstDeltaMs={}",
                            elapsed(started));
                }
                if (onDelta != null) {
                    onDelta.accept(piece);
                }
            };

            try (InputStream in = raw;
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(in, StandardCharsets.UTF_8), 256)) {
                LlmResponse parsed = parseSseStream(reader, timedDelta, onThinking);
                if (firstDeltaAt.get() >= 0) {
                    log.info("LATENCY stage=llm_stream_delta_span deltaSpanMs={}",
                            (System.nanoTime() - firstDeltaAt.get()) / 1_000_000);
                } else {
                    log.warn("LLM 流式未收到任何 content delta（可能整包返回或仅 tool_calls）");
                }
                return parsed;
            } finally {
                conn.disconnect();
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("LLM 流式调用失败: " + e.getMessage(), e);
        } finally {
            log.info("LATENCY stage=llm_http_stream model={} vision={} llmHttpMs={}",
                    model, v, elapsed(started));
        }
    }

    private Map<String, Object> buildText(String model, String prompt, List<Map<String, Object>> tools, boolean think) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        if (tools != null && !tools.isEmpty()) body.put("tools", tools);
        applyThinkingFlag(body, model, think);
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
        applyThinkingFlag(body, model, think);
        return body;
    }

    /**
     * 按模型写入思考开关。
     *
     * <p>DeepSeek V4：{@code thinking.type=enabled/disabled} + {@code reasoning_effort}；
     * Qwen：{@code enable_thinking}。</p>
     *
     * @param body  请求体
     * @param model 模型名
     * @param think 是否开启
     */
    static void applyThinkingFlag(Map<String, Object> body, String model, boolean think) {
        if (model == null || body == null) {
            return;
        }
        String lower = model.toLowerCase(Locale.ROOT);
        if (lower.contains("deepseek")) {
            Map<String, Object> thinking = new LinkedHashMap<>();
            thinking.put("type", think ? "enabled" : "disabled");
            body.put("thinking", thinking);
            if (think) {
                body.put("reasoning_effort", "high");
            }
            return;
        }
        if (think && (lower.startsWith("qwen") || lower.contains("qwq"))) {
            body.put("enable_thinking", true);
        }
    }

    /**
     * 解析 OpenAI 兼容 SSE 流并聚合为 {@link LlmResponse}。
     *
     * @param reader     行读取器
     * @param onDelta    正文增量；工具调用轮次不回调
     * @param onThinking 思考增量
     * @return 聚合结果
     */
    LlmResponse parseSseStream(BufferedReader reader, Consumer<String> onDelta) throws Exception {
        return parseSseStream(reader, onDelta, null);
    }

    /**
     * 解析 OpenAI 兼容 SSE（含 reasoning_content）。
     *
     * @param reader     行读取器
     * @param onDelta    正文增量
     * @param onThinking 思考增量
     * @return 聚合结果
     */
    LlmResponse parseSseStream(
            BufferedReader reader, Consumer<String> onDelta, Consumer<String> onThinking)
            throws Exception {
        StringBuilder content = new StringBuilder();
        Map<Integer, ToolCallAcc> toolAcc = new TreeMap<>();
        LlmResponse.TokenUsage usage = null;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            if (!line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.isEmpty() || "[DONE]".equals(data)) {
                if ("[DONE]".equals(data)) {
                    break;
                }
                continue;
            }
            JsonNode root = objectMapper.readTree(data);
            JsonNode err = root.path("error");
            if (!err.isMissingNode()) {
                throw new IllegalStateException("LLM错误: " + err.path("message").asText());
            }
            // 部分模型在非最后一帧也带 usage；始终取最后一次出现的
            LlmResponse.TokenUsage chunkUsage = parseUsage(root);
            if (chunkUsage != null) {
                usage = chunkUsage;
            }
            JsonNode delta = root.path("choices").path(0).path("delta");
            if (delta.isMissingNode() || delta.isNull()) {
                continue;
            }
            String thinkingPiece = firstNonBlank(
                    delta.path("reasoning_content").asText(null),
                    delta.path("reasoning").asText(null),
                    delta.path("thinking").asText(null));
            if (thinkingPiece != null) {
                if (onThinking != null) {
                    onThinking.accept(thinkingPiece);
                }
            }
            JsonNode tcs = delta.path("tool_calls");
            if (tcs.isArray() && !tcs.isEmpty()) {
                for (JsonNode tc : tcs) {
                    int index = tc.path("index").asInt(0);
                    ToolCallAcc acc = toolAcc.computeIfAbsent(index, i -> new ToolCallAcc());
                    if (!tc.path("id").asText("").isBlank()) {
                        acc.id = tc.path("id").asText();
                    }
                    JsonNode fn = tc.path("function");
                    if (!fn.path("name").asText("").isBlank()) {
                        acc.name = fn.path("name").asText();
                    }
                    String argsPiece = fn.path("arguments").asText(null);
                    if (argsPiece != null) {
                        acc.arguments.append(argsPiece);
                    }
                }
                continue;
            }
            String piece = delta.path("content").asText(null);
            if (piece != null && !piece.isEmpty()) {
                content.append(piece);
                if (onDelta != null && toolAcc.isEmpty()) {
                    onDelta.accept(piece);
                }
            }
        }
        if (!toolAcc.isEmpty()) {
            List<LlmResponse.ToolCall> list = new ArrayList<>();
            for (ToolCallAcc acc : toolAcc.values()) {
                list.add(new LlmResponse.ToolCall(
                        acc.id != null ? acc.id : "",
                        acc.name != null ? acc.name : "",
                        acc.arguments.toString()));
            }
            log.info("TOKEN parseSseStream tool_calls: usage={}", usage);
            return LlmResponse.toolCalls(list, usage);
        }
        if (content.isEmpty()) {
            throw new IllegalStateException("LLM 流式响应无 content 也无 tool_calls");
        }
        log.info("TOKEN parseSseStream text: usage={}", usage);
        return LlmResponse.text(content.toString(), usage);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private static final class ToolCallAcc {
        String id;
        String name;
        final StringBuilder arguments = new StringBuilder();
    }

    private LlmResponse parse(String json) {
        if (json == null || json.isBlank()) throw new IllegalStateException("LLM 返回空响应");
        JsonNode root = objectMapper.readTree(json);
        JsonNode err = root.path("error");
        if (!err.isMissingNode()) throw new IllegalStateException("LLM错误: " + err.path("message").asText());

        LlmResponse.TokenUsage usage = parseUsage(root);
        log.info("TOKEN parse (non-streaming): usage={}", usage);

        JsonNode msg = root.path("choices").path(0).path("message");
        JsonNode tcs = msg.path("tool_calls");
        if (tcs.isArray() && !tcs.isEmpty()) {
            List<LlmResponse.ToolCall> list = new ArrayList<>();
            for (JsonNode tc : tcs) {
                JsonNode fn = tc.path("function");
                list.add(new LlmResponse.ToolCall(tc.path("id").asText(), fn.path("name").asText(), fn.path("arguments").asText()));
            }
            return LlmResponse.toolCalls(list, usage);
        }
        String c = msg.path("content").asText(null);
        if (c == null || c.isBlank()) throw new IllegalStateException("LLM 响应无 content 也无 tool_calls");
        return LlmResponse.text(c, usage);
    }

    private static LlmResponse.TokenUsage parseUsage(JsonNode root) {
        JsonNode usageNode = root.path("usage");
        if (usageNode.isMissingNode()) return null;
        int prompt = usageNode.path("prompt_tokens").asInt(0);
        int completion = usageNode.path("completion_tokens").asInt(0);
        int total = usageNode.path("total_tokens").asInt(0);
        if (prompt == 0 && completion == 0 && total == 0) return null;
        return new LlmResponse.TokenUsage(prompt, completion, total);
    }

    private long elapsed(long s) { return (System.nanoTime() - s) / 1_000_000; }

    private String resolve(String userId, String key, String defaultValue) {
        if (userId == null) return defaultValue;
        return modelConfigStore.getOrDefault(userId, key, defaultValue);
    }

    private boolean resolve(String userId, String key, boolean defaultValue) {
        if (userId == null) return defaultValue;
        return modelConfigStore.getOrDefault(userId, key, defaultValue);
    }

    public record LlmResponse(String content, List<ToolCall> toolCalls, TokenUsage usage) {
        public record ToolCall(String id, String name, String arguments) {}
        public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {
            public TokenUsage add(TokenUsage other) {
                if (other == null) return this;
                return new TokenUsage(
                        this.promptTokens + other.promptTokens,
                        this.completionTokens + other.completionTokens,
                        this.totalTokens + other.totalTokens);
            }
        }
        public static LlmResponse text(String c) { return new LlmResponse(c, List.of(), null); }
        public static LlmResponse text(String c, TokenUsage u) { return new LlmResponse(c, List.of(), u); }
        public static LlmResponse toolCalls(List<ToolCall> calls) { return new LlmResponse(null, calls, null); }
        public static LlmResponse toolCalls(List<ToolCall> calls, TokenUsage u) { return new LlmResponse(null, calls, u); }
        public boolean hasToolCalls() { return !toolCalls.isEmpty(); }
    }
}
