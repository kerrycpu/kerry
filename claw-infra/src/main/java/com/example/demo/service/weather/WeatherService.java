package com.example.demo.service.weather;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 天气查询服务：调用心知天气 API，带内存缓存。
 *
 * <p>供 {@code WeatherTool} 调用，返回格式化中文天气文本或错误提示。</p>
 */
@Slf4j
@Service
public class WeatherService {

    private static final String API_URL =
            "https://api.seniverse.com/v3/weather/now.json";
    private static final int MAX_CACHE_ENTRIES = 500;

    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String apiKey;
    private final Duration cacheTtl;
    private final RestTemplate restTemplate;
    private final Map<String, CachedWeather> cache = new ConcurrentHashMap<>();

    /**
     * Spring 注入构造函数，从配置读取 API Key 与超时。
     */
    @Autowired
    public WeatherService(
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${seniverse.weather.api.key:}") String apiKey,
            @Value("${weather.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${weather.http.read-timeout:PT5S}") Duration readTimeout,
            @Value("${weather.cache.ttl:PT10M}") Duration cacheTtl) {
        this(objectMapper, clock, apiKey, cacheTtl,
                createRestTemplate(connectTimeout, readTimeout));
    }

    /**
     * 测试用构造函数，可注入 mock {@link RestTemplate}。
     */
    WeatherService(
            ObjectMapper objectMapper,
            Clock clock,
            String apiKey,
            Duration cacheTtl,
            RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.apiKey = apiKey;
        this.cacheTtl = cacheTtl;
        this.restTemplate = restTemplate;
    }

    /**
     * 查询指定城市当前天气。
     *
     * @param city 城市名，如「北京」「武汉」
     * @return 多行天气文本（城市、天气、温度等）；失败时返回以「错误：」开头的提示
     */
    public String getWeather(String city) {
        if (city == null || city.isBlank()) {
            log.warn("查询天气失败：城市名为空");
            return "错误：请输入城市名，例如 weather 北京";
        }

        String normalizedCity = city.trim();
        CachedWeather cached = cache.get(normalizedCity);
        if (cached != null && !cached.isExpired(clock.millis(), cacheTtl)) {
            log.info("天气缓存命中：{}", normalizedCity);
            return cached.result();
        }

        if (apiKey == null || apiKey.isBlank()) {
            log.warn("未配置心知天气 API Key");
            return "错误：天气服务未配置，请设置 SENIVERSE_API_KEY";
        }

        log.info("查询天气：{}", normalizedCity);
        String result = fetchFromApi(normalizedCity);
        if (isCityNotFound(result)) {
            String fallback = fallbackCityName(normalizedCity);
            if (fallback != null) {
                log.info("天气查询 fallback：{} → {}", normalizedCity, fallback);
                result = fetchFromApi(fallback);
            }
        }
        if (!isCityNotFound(result) && !result.startsWith("错误：")) {
            putCache(normalizedCity, result);
        }
        return result;
    }

    private String fetchFromApi(String city) {
        try {
            URI uri = UriComponentsBuilder.fromUriString(API_URL)
                    .queryParam("key", apiKey)
                    .queryParam("location", city)
                    .queryParam("language", "zh-Hans")
                    .queryParam("unit", "c")
                    .build()
                    .encode()
                    .toUri();

            long httpStarted = System.nanoTime();
            String json;
            try {
                json = restTemplate.getForObject(uri, String.class);
            } finally {
                log.info("LATENCY stage=weather_http weatherHttpMs={}",
                        (System.nanoTime() - httpStarted) / 1_000_000);
            }

            return parseWeather(json);

        } catch (HttpClientErrorException.NotFound e) {
            log.error("查询天气失败：NotFound");
            return cityNotFoundMessage(city);
        } catch (Exception e) {
            log.error("查询天气失败：{}", e.getClass().getSimpleName());
            return "错误：天气服务暂时不可用，请稍后重试";
        }
    }

    private static boolean isCityNotFound(String result) {
        return result != null && result.startsWith("错误：找不到城市");
    }

    private static String cityNotFoundMessage(String city) {
        return "错误：找不到城市「" + city + "」，可尝试单独区名（如「余杭」）或上级市名（如「杭州」）";
    }

    /**
     * 「杭州余杭」→「余杭」等：去掉常见双字市名前缀后再查。
     */
    static String fallbackCityName(String city) {
        if (city == null || city.length() < 4) {
            return null;
        }
        String[] triplePrefixes = {"哈尔滨", "石家庄", "乌鲁木齐", "呼和浩特"};
        for (String prefix : triplePrefixes) {
            if (city.startsWith(prefix) && city.length() > prefix.length()) {
                return city.substring(prefix.length());
            }
        }
        return city.substring(2);
    }

    /**
     * 解析心知天气 JSON 为可读文本。
     *
     * @param json API 响应 JSON 字符串
     * @return 格式化天气描述
     * @throws IllegalStateException 响应字段不完整时抛出
     */
    private String parseWeather(String json) {
        JsonNode root = objectMapper.readTree(json);
        JsonNode result = root.path("results").path(0);
        JsonNode location = result.path("location");
        JsonNode now = result.path("now");
        if (!location.path("name").isTextual()
                || !now.path("text").isTextual()
                || !now.path("temperature").isTextual()) {
            throw new IllegalStateException(
                    "心知天气 API 错误: " + root.path("status").asText("响应数据不完整"));
        }

        StringBuilder reply = new StringBuilder();
        reply.append("城市: ").append(location.path("name").asText()).append('\n');
        reply.append("天气: ").append(now.path("text").asText()).append('\n');
        reply.append("温度: ").append(now.path("temperature").asText()).append("°C");
        appendOptional(reply, "\n体感: ", now.path("feels_like"), "°C");
        appendOptional(reply, "\n湿度: ", now.path("humidity"), "%");
        appendOptional(reply, "\n风向: ", now.path("wind_direction"), "");
        appendOptional(reply, "\n风速: ", now.path("wind_speed"), " km/h");
        return reply.toString();
    }

    /**
     * 可选字段非空时追加到回复。
     *
     * @param reply  目标 StringBuilder
     * @param prefix 字段前缀，如「\n湿度: 」
     * @param value  JSON 节点
     * @param suffix 值后缀，如「%」
     */
    private void appendOptional(
            StringBuilder reply, String prefix, JsonNode value, String suffix) {
        if (value.isTextual() && !value.asText().isBlank()) {
            reply.append(prefix).append(value.asText()).append(suffix);
        }
    }

    /**
     * 写入天气缓存，必要时清理过期或最旧条目。
     *
     * @param city   规范化城市名
     * @param result 查询结果文本
     */
    private void putCache(String city, String result) {
        long now = clock.millis();
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.entrySet().removeIf(
                    entry -> entry.getValue().isExpired(now, cacheTtl));
        }
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.keySet().stream().findFirst().ifPresent(cache::remove);
        }
        cache.put(city, new CachedWeather(result, now));
    }

    /**
     * 创建带连接/读取超时的 RestTemplate。
     *
     * @param connectTimeout 连接超时
     * @param readTimeout    读取超时
     * @return 配置好的 RestTemplate
     */
    private static RestTemplate createRestTemplate(
            Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }

    /** 缓存条目：结果文本 + 创建时间戳。 */
    private record CachedWeather(String result, long createdAtMillis) {
        /** @return true 表示已超过 ttl */
        private boolean isExpired(long now, Duration ttl) {
            return now - createdAtMillis >= ttl.toMillis();
        }
    }
}
