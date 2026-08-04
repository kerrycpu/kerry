package com.example.demo.service.express.impl;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TianExpressService 响应解析与参数构造测试。
 */
class TianExpressServiceTest {

    /**
     * 指定快递公司时应解析轨迹并按时间倒序展示。
     */
    @Test
    void trackWithCompany_parsesTracesNewestFirst() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("""
                        {"code":200,"msg":"success","result":{
                        "status":4,"kuaidiname":"圆通速递","enkuaidiname":"yuantong",
                        "telephone":"95554","list":[
                        {"time":"2026-03-01 08:00:00","address":"武汉","content":"武汉转运中心"},
                        {"time":"2026-03-02 10:00:00","address":"上海","content":"已签收"}]}}
                        """);

        TianExpressService service = service(restTemplate);
        String result = service.track("73115984252335", "圆通", "").text();

        assertTrue(result.contains("圆通"));
        assertTrue(result.contains("73115984252335"));
        assertTrue(result.contains("已签收"));
        assertTrue(result.indexOf("已签收") < result.indexOf("武汉转运中心"));
    }

    /**
     * 未指定快递公司时不传 company 参数，由 API 自动识别。
     */
    @Test
    void trackWithoutCompany_omitsCompanyParam() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenAnswer(invocation -> {
                    URI uri = invocation.getArgument(0);
                    assertFalse(uri.toString().contains("company="));
                    return """
                            {"code":200,"msg":"success","result":{
                            "status":4,"kuaidiname":"圆通速递","list":[
                            {"time":"2026-03-02 10:00:00","content":"已签收"}]}}
                            """;
                });

        assertTrue(service(restTemplate).track("73115984252335", "", "").ok());
    }

    /**
     * 顺丰/中通应传递手机后四位。
     */
    @Test
    void trackWithPhoneTail_passesSenderPhone() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenAnswer(invocation -> {
                    URI uri = invocation.getArgument(0);
                    assertTrue(uri.toString().contains("senderphone=5678"));
                    return """
                            {"code":200,"msg":"success","result":{
                            "status":2,"kuaidiname":"顺丰速运","list":[
                            {"time":"2026-03-02 10:00:00","content":"运输中"}]}}
                            """;
                });

        assertTrue(service(restTemplate).track("SF123", "顺丰", "13812345678").ok());
    }

    /**
     * API 返回错误码时应给出可读提示。
     */
    @Test
    void returnsReadableErrorWhenApiFails() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("""
                        {"code":160,"msg":"当前未申请该API"}
                        """);

        assertTrue(service(restTemplate).track("123", "", "").errorMessage().contains("申请"));
    }

    /**
     * 未配置 Key 时应返回明确提示。
     */
    @Test
    void returnsErrorWhenApiKeyMissing() {
        TianExpressService service = new TianExpressService(
                new ObjectMapper(), "", "https://apis.tianapi.com/kuaidi/index", mock(RestTemplate.class));
        assertTrue(service.track("123", "", "").errorMessage().contains("TIAN_API_KEY"));
    }

    private TianExpressService service(RestTemplate restTemplate) {
        return new TianExpressService(
                new ObjectMapper(),
                "test-api-key",
                "https://apis.tianapi.com/kuaidi/index",
                restTemplate);
    }
}
