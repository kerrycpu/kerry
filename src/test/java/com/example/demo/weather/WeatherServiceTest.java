package com.example.demo.service.weather;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * WeatherService 心知天气 API 查询与缓存测试。
 */
class WeatherServiceTest {

    /**
     * 应解析完整响应并缓存结果。
     */
    @Test
    void parsesFullResponseAndCachesResult() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn(fullResponse());
        WeatherService service = service("secret", new MutableClock(), restTemplate);

        String first = service.getWeather(" 武汉 ");
        String second = service.getWeather("武汉");

        assertEquals("""
                城市: 武汉
                天气: 多云
                温度: 30°C
                体感: 33°C
                湿度: 72%
                风向: 东南
                风速: 8.5 km/h""", first);
        assertEquals(first, second);
        verify(restTemplate, times(1))
                .getForObject(any(URI.class), eq(String.class));
    }

    /**
     * 应支持免费版有限字段响应。
     */
    @Test
    void supportsLimitedFreeTierResponse() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("""
                        {"results":[{"location":{"name":"南京"},
                        "now":{"text":"晴","code":"0","temperature":"31"}}]}
                        """);
        WeatherService service = service("secret", new MutableClock(), restTemplate);

        assertEquals("城市: 南京\n天气: 晴\n温度: 31°C",
                service.getWeather("南京"));
    }

    /**
     * 缓存过期后应重新请求。
     */
    @Test
    void expiredCacheFetchesFreshWeather() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn(fullResponse());
        MutableClock clock = new MutableClock();
        WeatherService service = service("secret", clock, restTemplate);

        service.getWeather("武汉");
        clock.advance(Duration.ofMinutes(10));
        service.getWeather("武汉");

        verify(restTemplate, times(2))
                .getForObject(any(URI.class), eq(String.class));
    }

    /**
     * 缺少 API Key 时应返回配置错误且不发起 HTTP。
     */
    @Test
    void missingApiKeyReturnsConfigurationErrorWithoutHttpCall() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        WeatherService service = service("", new MutableClock(), restTemplate);

        assertTrue(service.getWeather("武汉").contains("SENIVERSE_API_KEY"));
        verifyNoInteractions(restTemplate);
    }

    private WeatherService service(
            String key, Clock clock, RestTemplate restTemplate) {
        return new WeatherService(
                new ObjectMapper(), clock, key, Duration.ofMinutes(10), restTemplate);
    }

    private String fullResponse() {
        return """
                {"results":[{"location":{"name":"武汉"},"now":{
                "text":"多云","code":"4","temperature":"30","feels_like":"33",
                "humidity":"72","wind_direction":"东南","wind_speed":"8.5"}}]}
                """;
    }

    private static final class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
