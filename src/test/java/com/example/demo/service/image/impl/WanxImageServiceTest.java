package com.example.demo.service.image.impl;

import com.example.demo.service.image.GenerationResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * WanxImageService 通义万相生图测试。
 */
class WanxImageServiceTest {

    @Test
    void missingApiKeyReturnsConfigurationError() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        WanxImageService service = service("", "", restTemplate);

        GenerationResult result = service.generate("a cat");

        assertFalse(result.ok());
        assertTrue(result.errorMessage().contains("DASHSCOPE"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void blankPromptReturnsValidationError() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        WanxImageService service = service("secret", "", restTemplate);

        GenerationResult result = service.generate("  ");

        assertFalse(result.ok());
        assertTrue(result.errorMessage().contains("图片描述"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void submitFailureReturnsError() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("{\"message\":\"invalid key\"}"));
        WanxImageService service = service("secret", "", restTemplate);

        GenerationResult result = service.generate("mountain");

        assertFalse(result.ok());
        verify(restTemplate).postForEntity(anyString(), any(HttpEntity.class), eq(String.class));
        verify(restTemplate, never()).exchange(anyString(), eq(HttpMethod.GET), any(), eq(String.class));
    }

    @Test
    void taskFailedReturnsError() throws Exception {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"output":{"task_id":"task-1"}}
                        """));
        when(restTemplate.exchange(anyString(), eq(HttpMethod.GET), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"output":{"task_status":"FAILED","message":"content blocked"}}
                        """));
        WanxImageService service = service("secret", "", restTemplate, 1, 0);

        GenerationResult result = service.generate("bad prompt");

        assertFalse(result.ok());
    }

    private WanxImageService service(String dashscopeKey, String visionKey, RestTemplate restTemplate) {
        return service(dashscopeKey, visionKey, restTemplate, 30, 2000);
    }

    private WanxImageService service(
            String dashscopeKey, String visionKey, RestTemplate restTemplate,
            int maxAttempts, long pollIntervalMs) {
        return new WanxImageService(
                new ObjectMapper(),
                dashscopeKey,
                visionKey,
                "wanx2.0-t2i-turbo",
                "1024*1024",
                maxAttempts,
                pollIntervalMs,
                restTemplate);
    }
}
