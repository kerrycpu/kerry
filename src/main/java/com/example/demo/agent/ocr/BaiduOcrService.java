package com.example.demo.agent.ocr;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * 百度 OCR——免费 50000 次/天，中文识别强
 * 申请地址：https://console.bce.baidu.com/ai/#/ai/ocr/overview/index
 */
@Slf4j
@Service
public class BaiduOcrService implements OcrService {

    private static final String TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token";
    private static final String OCR_URL = "https://aip.baidubce.com/rest/2.0/ocr/v1/general_basic";

    @Value("${baidu.ocr.api.key:}")
    private String apiKey;

    @Value("${baidu.ocr.secret.key:}")
    private String secretKey;

    private final RestTemplate restTemplate = new RestTemplate();
    private String cachedToken;
    private long tokenExpireTime;

    @Override
    public String recognize(byte[] imageBytes) {
        if (apiKey.isBlank() || secretKey.isBlank()) {
            return "OCR 未配置，请设置 baidu.ocr.api.key 和 baidu.ocr.secret.key";
        }

        try {
            String token = getAccessToken();
            String base64 = Base64.getEncoder().encodeToString(imageBytes);
            String body = "image=" + URLEncoder.encode(base64, StandardCharsets.UTF_8);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            HttpEntity<String> request = new HttpEntity<>(body, headers);
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    OCR_URL + "?access_token=" + token, request, Map.class);

            return extractWords(response.getBody());

        } catch (Exception e) {
            log.error("OCR 识别失败: {}", e.getMessage());
            return "";
        }
    }

    @SuppressWarnings("unchecked")
    private String extractWords(Map<String, Object> result) {
        if (result == null) return "";

        try {
            java.util.List<Map<String, String>> wordsList =
                    (java.util.List<Map<String, String>>) result.get("words_result");
            if (wordsList == null || wordsList.isEmpty()) return "";

            StringBuilder sb = new StringBuilder();
            for (Map<String, String> item : wordsList) {
                sb.append(item.get("words")).append("\n");
            }
            log.info("OCR 识别 {} 行文字", wordsList.size());
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private String getAccessToken() {
        if (cachedToken != null && System.currentTimeMillis() < tokenExpireTime) {
            return cachedToken;
        }

        String url = TOKEN_URL + "?grant_type=client_credentials"
                + "&client_id=" + apiKey + "&client_secret=" + secretKey;

        ResponseEntity<Map> response = restTemplate.postForEntity(url, null, Map.class);
        Map<String, Object> body = response.getBody();

        cachedToken = (String) body.get("access_token");
        int expiresIn = (Integer) body.get("expires_in");
        tokenExpireTime = System.currentTimeMillis() + (expiresIn - 60) * 1000L;

        log.info("获取百度 OCR token 成功，有效期 {} 秒", expiresIn);
        return cachedToken;
    }

}
