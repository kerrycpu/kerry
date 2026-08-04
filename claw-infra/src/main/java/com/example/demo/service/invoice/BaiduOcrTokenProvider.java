package com.example.demo.service.invoice;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * 百度 OCR 专用 access_token 管理器。
 *
 * <p>与语音的 {@code BaiduAccessTokenProvider} 模式相同，但读取 {@code baidu.ocr.*} 的 key。</p>
 */
@Slf4j
@Component
public class BaiduOcrTokenProvider {

    private static final String TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token";

    @Value("${baidu.ocr.api.key:}")
    private String apiKey;

    @Value("${baidu.ocr.secret.key:}")
    private String secretKey;

    private final RestTemplate restTemplate = new RestTemplate();
    private volatile String cachedToken;
    private volatile long tokenExpireTime;

    public boolean isConfigured() {
        return !apiKey.isBlank() && !secretKey.isBlank();
    }

    public synchronized String getAccessToken() {
        if (!isConfigured()) {
            throw new IllegalStateException("百度 OCR API 未配置（baidu.ocr.api.key / secret.key）");
        }
        if (cachedToken != null && System.currentTimeMillis() < tokenExpireTime) {
            return cachedToken;
        }
        String url = TOKEN_URL + "?grant_type=client_credentials"
                + "&client_id=" + apiKey + "&client_secret=" + secretKey;

        @SuppressWarnings("unchecked")
        Map<String, Object> body = restTemplate.postForObject(url, null, Map.class);
        if (body == null || body.get("access_token") == null) {
            throw new IllegalStateException("获取百度 OCR access_token 失败");
        }
        cachedToken = (String) body.get("access_token");
        int expiresIn = (Integer) body.get("expires_in");
        tokenExpireTime = System.currentTimeMillis() + (expiresIn - 60) * 1000L;
        log.info("百度 OCR Token 刷新成功，有效期 {} 秒", expiresIn);
        return cachedToken;
    }
}
