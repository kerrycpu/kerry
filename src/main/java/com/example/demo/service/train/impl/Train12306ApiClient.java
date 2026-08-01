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
        for (String endpoint : QUERY_ENDPOINTS) {
            try {
                List<String> rows = queryWithEndpoint(endpoint, fromCode, toCode, date, cookie);
                if (rows != null) {
                    log.info("LATENCY stage=train_api trainApiMs={} endpoint={} rows={}",
                            (System.nanoTime() - started) / 1_000_000, endpoint, rows.size());
                    return rows;
                }
            } catch (Exception e) {
                log.debug("12306 {} 查询失败: {}", endpoint, e.getMessage());
            }
        }
        throw new Train12306ApiException("12306 余票接口暂时不可用，请稍后再试");
    }

    private List<String> queryWithEndpoint(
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
            return null;
        }

        JsonNode root = objectMapper.readTree(response.getBody());
        if (root.path("httpstatus").asInt(-1) != 200) {
            return null;
        }
        JsonNode result = root.path("data").path("result");
        if (!result.isArray()) {
            return List.of();
        }
        List<String> rows = new ArrayList<>();
        result.forEach(node -> rows.add(node.asText("")));
        return rows;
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
