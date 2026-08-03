package com.example.demo.service.train.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 12306 余票 HTTP 客户端：init 取 Cookie，轮换 queryG/O/Z/A 查询。
 *
 * <p>区分「业务失败（未开售等）」与「接口全挂」；业务失败直接抛出 12306 原文提示。</p>
 */
@Slf4j
@Component
public class Train12306ApiClient {

    private static final String API_BASE = "https://kyfw.12306.cn";
    private static final String INIT_URL = API_BASE + "/otn/leftTicket/init";
    private static final List<String> QUERY_ENDPOINTS = List.of("queryG", "queryO", "queryZ", "queryA");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    /**
     * @param objectMapper   JSON 解析器
     * @param connectTimeout 连接超时
     * @param readTimeout    读取超时
     */
    @Autowired
    public Train12306ApiClient(
            ObjectMapper objectMapper,
            @Value("${train.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${train.http.read-timeout:PT10S}") Duration readTimeout) {
        this(objectMapper, createRestTemplate(connectTimeout, readTimeout));
    }

    Train12306ApiClient(ObjectMapper objectMapper, RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.restTemplate = restTemplate;
    }

    /**
     * 查询指定区间的余票原始 result 列表。
     *
     * @param fromCode 出发站 telecode
     * @param toCode   到达站 telecode
     * @param date     出发日期 yyyy-MM-dd
     * @return result 字符串列表；无车次时返回空列表
     * @throws Train12306ApiException 网络或接口失败
     */
    public List<String> queryTicketRows(String fromCode, String toCode, String date) {
        long started = System.nanoTime();
        String cookie = fetchSessionCookie();
        String lastBusinessError = null;
        for (String endpoint : QUERY_ENDPOINTS) {
            try {
                EndpointResult attempt = queryWithEndpoint(endpoint, fromCode, toCode, date, cookie);
                if (attempt.rows() != null) {
                    log.info("LATENCY stage=train_api trainApiMs={} endpoint={} rows={}",
                            (System.nanoTime() - started) / 1_000_000, endpoint, attempt.rows().size());
                    return attempt.rows();
                }
                if (attempt.businessError() != null && !attempt.businessError().isBlank()) {
                    lastBusinessError = attempt.businessError();
                    log.warn("12306 {} 业务失败: {}", endpoint, lastBusinessError);
                    // 未开售等业务错误无需轮换端点
                    break;
                }
            } catch (Exception e) {
                log.warn("12306 {} 查询异常: {}", endpoint, e.getMessage());
            }
        }
        if (lastBusinessError != null && !lastBusinessError.isBlank()) {
            throw new Train12306ApiException(normalizeBusinessMessage(lastBusinessError, date));
        }
        throw new Train12306ApiException("12306 余票接口暂时不可用，请稍后再试");
    }

    private EndpointResult queryWithEndpoint(
            String endpoint, String fromCode, String toCode, String date, String cookie) {
        URI uri = UriComponentsBuilder
                .fromUriString(API_BASE + "/otn/leftTicket/" + endpoint)
                .queryParam("leftTicketDTO.train_date", date)
                .queryParam("leftTicketDTO.from_station", fromCode)
                .queryParam("leftTicketDTO.to_station", toCode)
                .queryParam("purpose_codes", "ADULT")
                .build(true)
                .toUri();

        HttpHeaders headers = baseHeaders();
        headers.set(HttpHeaders.COOKIE, cookie);
        headers.set(HttpHeaders.REFERER, INIT_URL);

        ResponseEntity<String> response = restTemplate.exchange(
                uri, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            log.warn("12306 {} HTTP 异常 status={}", endpoint, response.getStatusCode());
            return EndpointResult.miss();
        }

        String body = response.getBody().trim();
        if (body.startsWith("<") || body.startsWith("<!")) {
            log.warn("12306 {} 返回 HTML 而非 JSON（可能被拦或会话失效）", endpoint);
            return EndpointResult.miss();
        }

        JsonNode root = objectMapper.readTree(body);
        int httpStatus = root.path("httpstatus").asInt(-1);
        if (httpStatus != 200) {
            log.warn("12306 {} httpstatus={}", endpoint, httpStatus);
            return EndpointResult.miss();
        }

        String messages = joinMessages(root.path("messages"));
        boolean okFlag = !root.path("status").isBoolean() || root.path("status").asBoolean(true);
        JsonNode data = root.path("data");
        JsonNode result = data.path("result");

        if (!okFlag || data.isMissingNode() || data.isNull()) {
            String hint = !messages.isBlank() ? messages : "查询失败（可能未开售或日期无效）";
            return EndpointResult.business(hint);
        }
        if (!result.isArray()) {
            if (!messages.isBlank()) {
                return EndpointResult.business(messages);
            }
            return EndpointResult.ok(List.of());
        }
        List<String> rows = new ArrayList<>();
        result.forEach(node -> rows.add(node.asText("")));
        if (rows.isEmpty() && !messages.isBlank()) {
            return EndpointResult.business(messages);
        }
        return EndpointResult.ok(rows);
    }

    private static String joinMessages(JsonNode messages) {
        if (messages == null || messages.isMissingNode() || messages.isNull()) {
            return "";
        }
        if (messages.isTextual()) {
            return messages.asText("").trim();
        }
        if (messages.isArray()) {
            List<String> parts = new ArrayList<>();
            messages.forEach(n -> {
                String t = n.asText("").trim();
                if (!t.isBlank()) {
                    parts.add(t);
                }
            });
            return String.join("；", parts);
        }
        return "";
    }

    private static String normalizeBusinessMessage(String raw, String date) {
        String msg = raw == null ? "" : raw.trim();
        if (msg.contains("未开售") || msg.contains("起售") || msg.contains("预售")
                || msg.contains("没有符合条件") || msg.contains("停运")) {
            return msg;
        }
        if (msg.isBlank()) {
            return "日期 " + date + " 暂无法查询余票（可能尚未开售，12306 普通票通常提前约 15 天）";
        }
        return msg + "（日期 " + date + "；若距出发较远，可能尚未开售）";
    }

    private String fetchSessionCookie() {
        HttpHeaders headers = baseHeaders();
        ResponseEntity<String> response = restTemplate.exchange(
                INIT_URL, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        List<String> setCookies = response.getHeaders().get(HttpHeaders.SET_COOKIE);
        if (setCookies == null || setCookies.isEmpty()) {
            throw new Train12306ApiException("无法获取 12306 会话 Cookie");
        }
        return String.join("; ", setCookies.stream()
                .map(cookie -> cookie.split(";", 2)[0])
                .toList());
    }

    private static HttpHeaders baseHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0");
        return headers;
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }

    private record EndpointResult(List<String> rows, String businessError) {
        static EndpointResult ok(List<String> rows) {
            return new EndpointResult(rows, null);
        }

        static EndpointResult miss() {
            return new EndpointResult(null, null);
        }

        static EndpointResult business(String message) {
            return new EndpointResult(null, message);
        }
    }

    /**
     * 12306 API 调用失败时抛出。
     */
    public static class Train12306ApiException extends RuntimeException {
        /**
         * @param message 错误说明
         */
        public Train12306ApiException(String message) {
            super(message);
        }
    }
}
