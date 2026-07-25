package com.example.demo.service.horoscope.impl;

import com.example.demo.service.horoscope.HoroscopeOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * JisuHoroscopeService 运势解析与缓存测试。
 */
class JisuHoroscopeServiceTest {

    @Test
    void parsesTodayFortuneAndCaches() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn(sampleResponse());

        MutableClock clock = new MutableClock();
        JisuHoroscopeService service = service(restTemplate, clock);

        HoroscopeOutcome first = service.query("狮子座", "", "today");
        HoroscopeOutcome second = service.query("狮子座", "", "week");

        assertTrue(first.text().contains("今日运势"));
        assertTrue(first.text().contains("狮子座"));
        assertTrue(second.text().contains("本周运势"));
        verify(restTemplate, times(1)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void missingApiKeyReturnsConfigurationError() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        JisuHoroscopeService service = new JisuHoroscopeService(
                new ObjectMapper(), Clock.systemUTC(), "", Duration.ofMinutes(30), restTemplate);

        assertTrue(service.query("白羊座", "", "today").errorMessage().contains("JISU_API_KEY"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void surfacesApiErrorMessage() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("{\"status\":202,\"msg\":\"星座ID不正确\"}");

        assertTrue(service(restTemplate, new MutableClock())
                .query("白羊座", "", "today").errorMessage().contains("星座ID不正确"));
    }

    private JisuHoroscopeService service(RestTemplate restTemplate, Clock clock) {
        return new JisuHoroscopeService(
                new ObjectMapper(), clock, "secret", Duration.ofMinutes(30), restTemplate);
    }

    private String sampleResponse() {
        return """
                {"status":0,"msg":"ok","result":{
                "astroid":5,"astroname":"狮子座","date":"2026-07-23",
                "today":"适合专注工作","tomorrow":"注意沟通","week":"本周整体平稳",
                "month":"本月财运不错","year":"本年宜学习",
                "summary":"综合运势良好","love":"感情温馨","money":"小有进账",
                "career":"事业顺利","health":"注意休息","color":"金色","number":"7","star":"白羊座"
                }}
                """;
    }

    private static final class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-07-23T12:00:00+08:00");

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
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
