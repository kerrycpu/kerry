package com.example.demo.service.mcdonalds.impl;

import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import com.example.demo.service.mcdonalds.McDonaldsOutcome;
import com.example.demo.service.mcdonalds.McDonaldsUserReplyFormatter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.Optional;

/**
 * 麦当劳 MCP Server HTTP 客户端（Streamable HTTP + JSON-RPC 2.0）。
 *
 * <p>鉴权：{@code Authorization: Bearer {MCP_TOKEN}}（§2.2 识别用户身份）。</p>
 */
@Slf4j
@Component
public class McDonaldsApiClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final McDonaldsUserBindingStore bindingStore;
    private final String mcpUrl;
    private final String devToken;
    private final boolean enabled;

    /**
     * @param objectMapper  JSON
     * @param bindingStore  用户 Token 绑定
     * @param mcpUrl        MCP 地址
     * @param devToken      开发 fallback Token
     * @param enabled       是否启用
     * @param connectTimeout 连接超时
     * @param readTimeout   读超时
     */
    public McDonaldsApiClient(
            ObjectMapper objectMapper,
            McDonaldsUserBindingStore bindingStore,
            @Value("${mcd.mcp.url:https://mcp.mcd.cn}") String mcpUrl,
            @Value("${mcd.mcp.dev-token:}") String devToken,
            @Value("${mcd.enabled:true}") boolean enabled,
            @Value("${mcd.http.connect-timeout:PT5S}") Duration connectTimeout,
            @Value("${mcd.http.read-timeout:PT30S}") Duration readTimeout) {
        this.objectMapper = objectMapper;
        this.bindingStore = bindingStore;
        this.mcpUrl = mcpUrl;
        this.devToken = devToken;
        this.enabled = enabled;
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
        log.info("麦当劳 MCP 客户端初始化: url={} enabled={} devTokenConfigured={}",
                mcpUrl, enabled, devToken != null && !devToken.isBlank());
    }

    /**
     * 调用 MCP Tool（按 userId 取 Bearer Token）。
     *
     * @param userId   微信用户 ID
     * @param toolName MCP 工具名
     * @param args     参数
     * @return 调用结果
     */
    public McDonaldsOutcome callTool(String userId, String toolName, ObjectNode args) {
        if (!enabled) {
            return McDonaldsOutcome.fail("麦当劳 MCP 未启用");
        }
        Optional<String> token = resolveToken(userId);
        if (token.isEmpty()) {
            return McDonaldsOutcome.fail("请先绑定麦当劳 MCP Token");
        }
        try {
            JsonNode result = invokeRpc(token.get(), toolName, args);
            String raw = result == null ? null : result.toString();
            String text = McDonaldsUserReplyFormatter.format(toolName, formatResult(result), raw, objectMapper);
            log.info("麦当劳 MCP 成功 tool={} textLen={}", toolName, text == null ? 0 : text.length());
            return McDonaldsOutcome.ok(text, raw);
        } catch (Exception e) {
            log.warn("麦当劳 MCP 调用失败 tool={} err={}", toolName, e.getMessage());
            return McDonaldsOutcome.fail("麦当劳 MCP 调用失败：" + e.getMessage());
        }
    }

    /**
     * 开发联调：使用 dev-token 调用（不依赖 user 绑定）。
     *
     * @param toolName 工具名
     * @param args     参数
     * @return 结果
     */
    public McDonaldsOutcome callToolWithDevToken(String toolName, ObjectNode args) {
        if (!enabled) {
            return McDonaldsOutcome.fail("麦当劳 MCP 未启用");
        }
        if (devToken == null || devToken.isBlank()) {
            return McDonaldsOutcome.fail("未配置 mcd.mcp.dev-token");
        }
        try {
            JsonNode result = invokeRpc(devToken, toolName, args);
            String raw = result == null ? null : result.toString();
            return McDonaldsOutcome.ok(
                    McDonaldsUserReplyFormatter.format(toolName, formatResult(result), raw, objectMapper),
                    raw);
        } catch (Exception e) {
            return McDonaldsOutcome.fail("麦当劳 MCP 调用失败：" + e.getMessage());
        }
    }

    private Optional<String> resolveToken(String userId) {
        if (userId != null) {
            try {
                return Optional.of(bindingStore.require(userId).mcpToken());
            } catch (IllegalStateException ignored) {
                // fall through dev token for local only when userId is test
            }
        }
        if (devToken != null && !devToken.isBlank()) {
            return Optional.of(devToken);
        }
        return Optional.empty();
    }

    private JsonNode invokeRpc(String bearerToken, String toolName, ObjectNode arguments) throws Exception {
        ObjectNode request = objectMapper.createObjectNode();
        request.put("jsonrpc", "2.0");
        request.put("method", "tools/call");
        request.put("id", System.currentTimeMillis());
        ObjectNode params = request.putObject("params");
        params.put("name", toolName);
        params.set("arguments", arguments == null ? objectMapper.createObjectNode() : arguments);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(bearerToken);

        ResponseEntity<String> response = restTemplate.postForEntity(
                mcpUrl, new HttpEntity<>(request.toString(), headers), String.class);

        JsonNode root = objectMapper.readTree(response.getBody());
        JsonNode error = root.path("error");
        if (!error.isMissingNode()) {
            throw new IllegalStateException(error.path("message").asText("MCP 错误"));
        }
        JsonNode mcpResult = root.path("result");
        JsonNode payload = extractPayload(mcpResult);
        return buildRawPayload(mcpResult, payload);
    }

    /**
     * 组装可供 {@link com.example.demo.service.mcdonalds.McDonaldsMcpParsers} 解析的 raw 载荷。
     */
    private JsonNode buildRawPayload(JsonNode mcpResult, JsonNode payload) {
        if (payload == null || payload.isMissingNode()) {
            return payload;
        }
        if (!payload.has("_text")) {
            return payload;
        }
        ObjectNode composite = objectMapper.createObjectNode();
        composite.put("_text", payload.path("_text").asText(""));
        JsonNode structured = mcpResult.path("structuredContent");
        if (!structured.isMissingNode() && structured.isObject() && !structured.isEmpty()) {
            composite.set("_structured", structured);
        }
        return composite;
    }

    private JsonNode extractPayload(JsonNode mcpResult) throws Exception {
        if (mcpResult.path("isError").asBoolean(false)) {
            String errText = extractTextContent(mcpResult);
            throw new IllegalStateException(errText.isBlank() ? "MCP 工具返回错误" : errText);
        }

        String textContent = extractTextContent(mcpResult);
        JsonNode structured = mcpResult.path("structuredContent");

        JsonNode jsonFromText = tryParseJsonRoot(textContent);
        if (jsonFromText != null && hasStructuredListData(jsonFromText)) {
            return jsonFromText;
        }

        if (hasStructuredMenuData(structured)) {
            return structured;
        }

        // 活动日历/券列表等：正文在 content markdown，structured 往往只有「请求成功」
        if (!textContent.isBlank() && (isGenericAckStructured(structured) || textContent.length() > textFromStructured(structured))) {
            return wrapTextNode(textContent);
        }

        if (hasMeaningfulStructured(structured)) {
            return structured;
        }

        if (!textContent.isBlank()) {
            return wrapTextNode(textContent);
        }
        return mcpResult;
    }

    private ObjectNode wrapTextNode(String text) {
        ObjectNode wrapper = objectMapper.createObjectNode();
        wrapper.put("_text", text);
        return wrapper;
    }

    private JsonNode tryParseJsonRoot(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return objectMapper.readTree(text.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasStructuredListData(JsonNode root) {
        if (root == null || !root.isObject()) {
            return false;
        }
        JsonNode data = root.path("data");
        if (data.isObject()) {
            return hasStructuredMenuData(root)
                    || data.path("addresses").isArray() && !data.path("addresses").isEmpty()
                    || data.path("stores").isArray() && !data.path("stores").isEmpty();
        }
        return root.path("addresses").isArray() && !root.path("addresses").isEmpty()
                || root.path("stores").isArray() && !root.path("stores").isEmpty();
    }

    private static boolean hasStructuredMenuData(JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        JsonNode data = node.path("data");
        if (!data.isObject()) {
            return false;
        }
        return data.path("categories").isArray() && !data.path("categories").isEmpty()
                && data.path("meals").isObject() && !data.path("meals").isEmpty();
    }

    private int textFromStructured(JsonNode structured) {
        if (structured == null || structured.isMissingNode() || structured.isNull()) {
            return 0;
        }
        if (structured.has("data")) {
            JsonNode data = structured.get("data");
            if (data.isTextual()) {
                return data.asText("").length();
            }
            return data.toString().length();
        }
        if (structured.has("_text")) {
            return structured.path("_text").asText("").length();
        }
        return structured.toString().length();
    }

    private boolean isGenericAckStructured(JsonNode structured) {
        if (structured == null || structured.isMissingNode() || structured.isNull() || !structured.isObject()) {
            return false;
        }
        if (structured.has("data")) {
            JsonNode data = structured.get("data");
            if (data.isTextual() && data.asText("").length() > 20) {
                return false;
            }
            if (data.isObject() && !data.isEmpty()) {
                return false;
            }
            if (data.isArray() && !data.isEmpty()) {
                return false;
            }
        }
        String message = structured.path("message").asText("");
        return "请求成功".equals(message) || "success".equalsIgnoreCase(message);
    }

    private String extractTextContent(JsonNode mcpResult) {
        JsonNode content = mcpResult.path("content");
        if (!content.isArray()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (JsonNode item : content) {
            if ("text".equals(item.path("type").asText("")) && item.has("text")) {
                String text = item.path("text").asText("");
                if (!text.isBlank()) {
                    if (!builder.isEmpty()) {
                        builder.append('\n');
                    }
                    builder.append(text);
                }
            }
        }
        return builder.toString();
    }

    private static boolean hasMeaningfulStructured(JsonNode node) {
        if (!hasMeaningfulNode(node)) {
            return false;
        }
        if (!node.isObject()) {
            return true;
        }
        if (node.has("data")) {
            JsonNode data = node.get("data");
            if (data.isTextual() && !data.asText("").isBlank()) {
                return true;
            }
            if ((data.isObject() || data.isArray()) && !data.isEmpty()) {
                return true;
            }
        }
        return !isGenericAckOnly(node);
    }

    private static boolean isGenericAckOnly(JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        String message = node.path("message").asText("");
        boolean genericMessage = "请求成功".equals(message) || "success".equalsIgnoreCase(message);
        if (!genericMessage) {
            return false;
        }
        for (String field : new String[]{"success", "code", "message", "datetime", "traceId"}) {
            if (node.has(field) && node.size() > 5) {
                return false;
            }
        }
        return node.size() <= 5;
    }

    private String formatResult(JsonNode node) {
        if (node == null || node.isMissingNode()) {
            return "（无返回内容）";
        }
        if (node.has("_text")) {
            return sanitizeForWeChat(node.path("_text").asText(""));
        }
        if (node.has("data")) {
            JsonNode data = node.get("data");
            if (data.isTextual()) {
                String dataText = data.asText("");
                if (!dataText.isBlank()) {
                    return sanitizeForWeChat(dataText);
                }
            } else if (!data.isNull() && !data.isMissingNode()) {
                String compact = data.toString();
                return compact.length() > 2000 ? compact.substring(0, 2000) + "…" : compact;
            }
        }
        if (node.has("message") && !isGenericAckOnly(node)) {
            return node.path("message").asText(node.toString());
        }
        if (node.has("message") && isGenericAckOnly(node)) {
            return "（无返回内容）";
        }
        String compact = node.toString();
        return compact.length() > 2000 ? compact.substring(0, 2000) + "…" : compact;
    }

    private static String sanitizeForWeChat(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        return text.replaceAll("<img[^>]*>", "[图片]")
                .replaceAll("(?m)^\\s*$", "")
                .trim();
    }

    private static boolean hasMeaningfulNode(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return false;
        }
        if (node.isObject()) {
            return !node.isEmpty();
        }
        if (node.isArray()) {
            return !node.isEmpty();
        }
        return true;
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }
}
