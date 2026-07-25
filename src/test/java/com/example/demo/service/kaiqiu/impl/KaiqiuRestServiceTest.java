package com.example.demo.service.kaiqiu.impl;

import com.example.demo.service.kaiqiu.KaiqiuOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * KaiqiuRestService 登录、列表与选手查询测试。
 */
class KaiqiuRestServiceTest {

    /**
     * 未配置账号时仍可查询公开赛事列表。
     */
    @Test
    void listMatches_worksWithoutCredentials() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.exchange(any(URI.class), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"code":1,"msg":"","data":{"data":[
                        {"eventid":"105903","title":"周末积分赛","status":"报名中",
                        "starttime":"2026-08-23 08:30","deadline":"2026-08-15 23:30",
                        "province":"浙江","city":"杭州","location":"萧山体育馆",
                        "arena_name":"萧山体育馆","membernum":"50"}]}}
                        """));

        KaiqiuRestService service = new KaiqiuRestService(
                new ObjectMapper(),
                "https://kaiqiuwang.cc/xcx/public/index.php/api",
                "", "", "", "30.21", "120.21", Duration.ofMinutes(30), restTemplate);
        assertTrue(service.listMatches("杭州", 1).ok());
    }

    /**
     * 登录成功后应能解析赛事列表。
     */
    @Test
    void listMatches_parsesEventsAfterLogin() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.exchange(any(URI.class), any(HttpMethod.class), any(HttpEntity.class), eq(String.class)))
                .thenAnswer(invocation -> {
                    URI uri = invocation.getArgument(0);
                    HttpMethod method = invocation.getArgument(1);
                    if (method == HttpMethod.POST && uri.toString().endsWith("/user/login")) {
                        return ResponseEntity.ok("""
                                {"code":1,"data":{"userinfo":{"token":"t1","user_id":"99"}}}
                                """);
                    }
                    if (method == HttpMethod.POST && uri.toString().endsWith("/match/lists")) {
                        return ResponseEntity.ok("""
                                {"code":1,"msg":"","data":{"data":[
                                {"eventid":"105903","title":"周末积分赛","status":"报名中",
                                "starttime":"2026-08-23 08:30","deadline":"2026-08-15 23:30",
                                "province":"浙江","city":"杭州","location":"萧山体育馆",
                                "arena_name":"萧山体育馆","membernum":"50"}]}}
                                """);
                    }
                    return ResponseEntity.ok("{}");
                });

        KaiqiuRestService service = service(restTemplate);
        KaiqiuOutcome outcome = service.listMatches("杭州", 1);

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("周末积分赛"));
        assertTrue(outcome.text().contains("105903"));
    }

    /**
     * 未配置账号时查详细战绩应提示配置。
     */
    @Test
    void playerRecord_requiresCredentials() {
        KaiqiuRestService service = new KaiqiuRestService(
                new ObjectMapper(), "https://kaiqiuwang.cc/xcx/public/index.php/api",
                "", "", "", "30.21", "120.21", Duration.ofMinutes(30), mock(RestTemplate.class));
        assertTrue(service.getPlayerRecord("张三", 1).errorMessage().contains("KAIQIU"));
    }

    /**
     * 选手搜索应返回匹配列表（无需登录）。
     */
    @Test
    void searchPlayer_returnsMatches() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.exchange(any(URI.class), eq(HttpMethod.GET), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"code":1,"data":{"data":[
                        {"uid":"404523","realname":"测试选手","score":"1834","residecity":"杭州"}]}}
                        """));

        KaiqiuRestService service = new KaiqiuRestService(
                new ObjectMapper(),
                "https://kaiqiuwang.cc/xcx/public/index.php/api",
                "", "", "", "30.21", "120.21", Duration.ofMinutes(30), restTemplate);
        assertTrue(service.searchPlayer("测试", 1).text().contains("测试选手"));
    }

    private KaiqiuRestService service(RestTemplate restTemplate) {
        return new KaiqiuRestService(
                new ObjectMapper(),
                "https://kaiqiuwang.cc/xcx/public/index.php/api",
                "test-account",
                "test-password",
                "test-open-id",
                "30.21",
                "120.21",
                Duration.ofMinutes(30),
                restTemplate);
    }
}
