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
                "astroid":5,"astroname":"狮子座",
                "today":{"date":"2026-07-23","presummary":"适合专注工作",
                "summary":"4","love":"3","money":"4","career":"4","health":"80%",
                "color":"金色","number":"7","star":"白羊座"},
                "tomorrow":{"date":"2026-07-24","presummary":"注意沟通"},
                "week":{"date":"2026-07-21~07-27","money":"本周整体平稳","career":"事业顺利"},
                "month":{"date":"2026-07","summary":"本月财运不错"},
                "year":{"date":"2026","summary":"本年宜学习"}
                }}
                """;
    }

    @Test
    void parsesNestedApiResponse() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn(sampleResponse());

        HoroscopeOutcome outcome = service(restTemplate, new MutableClock())
                .query("狮子座", "", "today");

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("适合专注工作"));
        assertTrue(outcome.text().contains("幸运色：金色"));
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
