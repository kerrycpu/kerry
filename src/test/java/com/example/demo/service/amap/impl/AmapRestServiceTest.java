package com.example.demo.service.amap.impl;

import com.example.demo.service.amap.AmapOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * AmapRestService 高德 API 测试。
 */
class AmapRestServiceTest {

    @Test
    void missingApiKeyReturnsConfigurationErrorWithoutHttpCall() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        AmapRestService service = new AmapRestService(new ObjectMapper(), "", restTemplate);

        AmapOutcome outcome = service.searchPoi("咖啡", "北京", 3);

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("AMAP_API_KEY"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void searchPoi_parsesResults() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(), eq(String.class)))
                .thenReturn("""
                        {"status":"1","pois":[
                          {"name":"星巴克","address":"阜通东大街","cityname":"北京市","type":"咖啡","location":"116.48,39.99"}
                        ]}
                        """);
        AmapRestService service = new AmapRestService(new ObjectMapper(), "secret", restTemplate);

        AmapOutcome outcome = service.searchPoi("咖啡", "北京", 3);

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("星巴克"));
        assertTrue(outcome.text().contains("阜通东大街"));
    }

    @Test
    void geocode_parsesLocation() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(), eq(String.class)))
                .thenReturn("""
                        {"status":"1","geocodes":[
                          {"formatted_address":"北京市朝阳区阜通东大街6号","location":"116.481488,39.990464","level":"门牌号"}
                        ]}
                        """);
        AmapRestService service = new AmapRestService(new ObjectMapper(), "secret", restTemplate);

        AmapOutcome outcome = service.geocode("北京市朝阳区阜通东大街6号", "北京");

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("116.481488,39.990464"));
    }

    @Test
    void drivingRoute_withCoordinates() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.getForObject(any(), eq(String.class)))
                .thenReturn("""
                        {"status":"1","route":{"paths":[{
                          "distance":"12500","duration":"1800",
                          "steps":[{"instruction":"沿<strong>阜通东大街</strong>向东行驶"}]
                        }]}}
                        """);
        AmapRestService service = new AmapRestService(new ObjectMapper(), "secret", restTemplate);

        AmapOutcome outcome = service.drivingRoute("116.48,39.99", "116.50,40.01");

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("12.5 公里"));
        assertTrue(outcome.text().contains("30 分钟"));
    }
}
