package com.example.demo.service.search.impl;

import com.example.demo.service.search.ImageBytesOutcome;
import com.example.demo.service.search.SearchOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SerperSearchService 联网搜索 API 测试。
 */
class SerperSearchServiceTest {

    @Test
    void missingApiKeyReturnsConfigurationErrorWithoutHttpCall() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        SerperSearchService service = service("", restTemplate);

        SearchOutcome outcome = service.search("今日新闻");

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("SERPER_API_KEY"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void blankQueryReturnsValidationErrorWithoutHttpCall() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        SerperSearchService service = service("secret", restTemplate);

        SearchOutcome outcome = service.search("   ");

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("搜索关键词"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void parsesOrganicResultsFromJson() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"organic":[
                          {"title":"结果一","snippet":"摘要一","link":"https://one.example"},
                          {"title":"结果二","snippet":"摘要二","link":"https://two.example"}
                        ]}
                        """));
        SerperSearchService service = service("secret", restTemplate);

        SearchOutcome outcome = service.search("测试");

        assertTrue(outcome.ok());
        assertEquals(2, outcome.results().size());
        assertEquals("结果一", outcome.results().get(0).title());
        assertEquals("https://two.example", outcome.results().get(1).url());
    }

    @Test
    void searchAndDownloadImages_missingApiKey() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        SerperSearchService service = service("", restTemplate);

        ImageBytesOutcome outcome = service.searchAndDownloadImages("cat", 1);

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("SERPER_API_KEY"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void searchAndDownloadImages_downloadsFromImageUrl() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(eq("https://google.serper.dev/images"),
                any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("""
                        {"images":[{"title":"猫","imageUrl":"https://img.example/a.png"}]}
                        """));
        when(restTemplate.getForObject("https://img.example/a.png", byte[].class))
                .thenReturn(new byte[]{1, 2, 3});
        SerperSearchService service = service("secret", restTemplate);

        ImageBytesOutcome outcome = service.searchAndDownloadImages("cat", 1);

        assertTrue(outcome.ok());
        assertEquals(1, outcome.imageBytes().size());
        assertEquals(3, outcome.imageBytes().get(0).length);
    }

    @Test
    void searchAndDownloadImages_emptyResults() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.postForEntity(eq("https://google.serper.dev/images"),
                any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("{\"images\":[]}"));
        SerperSearchService service = service("secret", restTemplate);

        ImageBytesOutcome outcome = service.searchAndDownloadImages("none", 1);

        assertTrue(outcome.ok());
        assertTrue(outcome.imageBytes().isEmpty());
    }

    private SerperSearchService service(String apiKey, RestTemplate restTemplate) {
        return new SerperSearchService(new ObjectMapper(), apiKey, 5_242_880, restTemplate);
    }
}
