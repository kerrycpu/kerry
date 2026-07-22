package com.example.demo.service.speech.baidu;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * 百度语音 API 共用 access_token 管理器。
 *
 * <p>ASR 与 TTS 共用同一套 API Key，token 内存缓存并在过期前 60 秒刷新。</p>
 */
@Slf4j
@Component
public class BaiduAccessTokenProvider {

    private static final String TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token";

    @Value("${baidu.speech.api.key:}")
    private String apiKey;

    @Value("${baidu.speech.secret.key:}")
    private String secretKey;

    private final RestTemplate restTemplate = new RestTemplate();
    private String cachedToken;
    private long tokenExpireTime;

    /**
     * 检查百度语音 API 是否已配置 Key。
     *
     * @return apiKey 与 secretKey 均非空时返回 true
     */
    public boolean isConfigured() {
        return !apiKey.isBlank() && !secretKey.isBlank();
    }

    /**
     * 获取有效的百度 access_token，必要时向 OAuth 接口刷新。
     *
     * @return 可用的 access_token
     * @throws IllegalStateException 未配置 Key 或刷新失败时抛出
     */
    /** ASR/TTS 调用前 → 此方法：用 API Key 换 token（缓存 30 天，过期前 60s 刷新） */
    public synchronized String getAccessToken() {
        if (!isConfigured()) {
            throw new IllegalStateException("百度语音 API 未配置");
        }
        if (cachedToken != null && System.currentTimeMillis() < tokenExpireTime) {
            return cachedToken;
        }

        String url = TOKEN_URL + "?grant_type=client_credentials"
                + "&client_id=" + apiKey + "&client_secret=" + secretKey;

        @SuppressWarnings("unchecked")
        Map<String, Object> body = restTemplate.postForObject(url, null, Map.class);
        if (body == null || body.get("access_token") == null) {
            throw new IllegalStateException("获取百度 access_token 失败");
        }

        cachedToken = (String) body.get("access_token");
        int expiresIn = (Integer) body.get("expires_in");
        tokenExpireTime = System.currentTimeMillis() + (expiresIn - 60) * 1000L;

        log.info("获取百度 token（语音）成功，有效期 {} 秒", expiresIn);
        return cachedToken;
    }
}
