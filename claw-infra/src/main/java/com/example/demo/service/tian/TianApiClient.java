package com.example.demo.service.tian;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;

/**
 * 天行数据（天聚数行）公用 HTTP 客户端。
 *
 * <p>统一封装 API Key 注入、响应 code 校验，供 news/calendar/joke 等服务复用。</p>
 */
@Slf4j
@Component
public class TianApiClient {

    private final String apiKey;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public TianApiClient(
            ObjectMapper objectMapper,
            @Value("${tian.api.key:}") String apiKey,
            @Value("${tian.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${tian.http.read-timeout:PT5S}") Duration readTimeout) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
    }

    /**
     * 调用天行 API 并返回 result 节点（已校验 code==200）。
     *
     * @param endpoint 接口路径，如 "bulletin"、"jiejiari"、"saylove"
     * @param extraParams 额外查询参数（可为 null）
     * @return result JSON 节点
     * @throws TianApiException code != 200 或网络异常
     */
    public JsonNode call(String endpoint, java.util.Map<String, String> extraParams) {
        if (apiKey.isBlank()) {
            throw new TianApiException("天行数据未配置，请在 .env 设置 TIAN_API_KEY");
        }
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString("https://apis.tianapi.com/" + endpoint + "/index")
                .queryParam("key", apiKey);
        if (extraParams != null) {
            extraParams.forEach(builder::queryParam);
        }
        URI uri = builder.build().encode().toUri();

        long started = System.nanoTime();
        String json;
        try {
            json = restTemplate.getForObject(uri, String.class);
        } catch (Exception e) {
            throw new TianApiException("天行 API 请求失败: " + e.getMessage(), e);
        } finally {
            log.info("LATENCY stage=tian_api tianApiMs={} endpoint={}",
                    (System.nanoTime() - started) / 1_000_000, endpoint);
        }

        try {
            JsonNode root = objectMapper.readTree(json);
            int code = root.path("code").asInt(-1);
            if (code != 200) {
                String msg = root.path("msg").asText("");
                throw new TianApiException(mapErrorCode(code, msg));
            }
            return root.path("result");
        } catch (TianApiException e) {
            throw e;
        } catch (Exception e) {
            throw new TianApiException("天行 API 响应解析失败: " + e.getMessage(), e);
        }
    }

    private static String mapErrorCode(int code, String msg) {
        return switch (code) {
            case 150 -> "天行 API 可用次数不足";
            case 160 -> "天行 API 接口未申请，请先在天行控制台订阅";
            case 230, 240 -> "天行 API Key 无效，请检查 TIAN_API_KEY";
            default -> msg.isBlank() ? "天行 API 错误（code=" + code + "）" : msg;
        };
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }

    /**
     * 天行 API 异常。
     */
    public static class TianApiException extends RuntimeException {
        public TianApiException(String message) {
            super(message);
        }
        public TianApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
