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

    public LlmClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public LlmResponse call(String prompt) { return call(prompt, null, null); }
    public LlmResponse call(String prompt, byte[] imageBytes) { return call(prompt, imageBytes, null); }

    /** LlmService → 此方法 → 组装 HTTP 请求体（含 tools 数组）→ POST API → 返回 LlmResponse */
    public LlmResponse call(String prompt, byte[] imageBytes, List<Map<String, Object>> tools) {
        long started = System.nanoTime();
        boolean v = imageBytes != null;
        String key = v ? visionApiKey : textApiKey;
        String url = v ? visionApiUrl : textApiUrl;
        String model = v ? visionModel : textModel;
        boolean think = v ? visionEnableThinking : textEnableThinking;

        try {
            if (key.isBlank()) throw new IllegalStateException(v ? "未配置视觉模型" : "未配置文本模型");

            Map<String, Object> body = v
                    ? buildMultimodal(model, prompt, imageBytes, tools, think)
                    : buildText(model, prompt, tools, think);

            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            h.set("Authorization", "Bearer " + key);
            ResponseEntity<String> r = restTemplate.postForEntity(url, new HttpEntity<>(body, h), String.class);
            return parse(r.getBody());
        } finally {
            log.info("LATENCY stage=llm_http model={} vision={} llmHttpMs={}",
                    model, v, elapsed(started));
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
        return streamCall(prompt, imageBytes, tools, onDelta, null);
    }

    /**
     * 流式调用（含思考增量）。
     *
     * @param prompt      用户/系统拼好的 prompt
     * @param imageBytes  视觉输入；纯文本时 null
     * @param tools       OpenAI tools；可为 null
     * @param onDelta     正文增量
     * @param onThinking  思考增量（{@code reasoning_content} 等）
     * @return 聚合后的完整响应
     */
    public LlmResponse streamCall(
            String prompt,
            byte[] imageBytes,
            List<Map<String, Object>> tools,
            Consumer<String> onDelta,
            Consumer<String> onThinking) {
        long started = System.nanoTime();
        boolean v = imageBytes != null;
        String key = v ? visionApiKey : textApiKey;
        String url = v ? visionApiUrl : textApiUrl;
        String model = v ? visionModel : textModel;
        boolean think = v ? visionEnableThinking : textEnableThinking;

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
            return LlmResponse.toolCalls(list);
        }
        if (content.isEmpty()) {
            throw new IllegalStateException("LLM 流式响应无 content 也无 tool_calls");
        }
        return LlmResponse.text(content.toString());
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

        JsonNode msg = root.path("choices").path(0).path("message");
        JsonNode tcs = msg.path("tool_calls");
        if (tcs.isArray() && !tcs.isEmpty()) {
            List<LlmResponse.ToolCall> list = new ArrayList<>();
            for (JsonNode tc : tcs) {
                JsonNode fn = tc.path("function");
                list.add(new LlmResponse.ToolCall(tc.path("id").asText(), fn.path("name").asText(), fn.path("arguments").asText()));
            }
            return LlmResponse.toolCalls(list);
        }
        String c = msg.path("content").asText(null);
        if (c == null || c.isBlank()) throw new IllegalStateException("LLM 响应无 content 也无 tool_calls");
        return LlmResponse.text(c);
    }

    private long elapsed(long s) { return (System.nanoTime() - s) / 1_000_000; }

    public record LlmResponse(String content, List<ToolCall> toolCalls) {
        public record ToolCall(String id, String name, String arguments) {}
        public static LlmResponse text(String c) { return new LlmResponse(c, List.of()); }
        public static LlmResponse toolCalls(List<ToolCall> calls) { return new LlmResponse(null, calls); }
        public boolean hasToolCalls() { return !toolCalls.isEmpty(); }
    }
}
