package com.example.demo.service.drawio;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * 将 Mermaid 源码渲染为 PNG 字节（经 mermaid.ink 公共服务）。
 *
 * <p>用于微信等 IM 场景直接发送流程图图片，而非跳转 draw.io 编辑器。</p>
 */
@Slf4j
@Service
public class MermaidRenderService {

    private final RestTemplate restTemplate;
    private final String baseUrl;
    private final boolean enabled;

    /**
     * @param baseUrl         mermaid.ink 根地址
     * @param enabled         是否启用在线渲染
     * @param connectTimeout  HTTP 连接超时
     * @param readTimeout     HTTP 读取超时
     */
    public MermaidRenderService(
            @Value("${drawio.mermaid.base-url:https://mermaid.ink}") String baseUrl,
            @Value("${drawio.mermaid.enabled:true}") boolean enabled,
            @Value("${drawio.mermaid.connect-timeout:5s}") Duration connectTimeout,
            @Value("${drawio.mermaid.read-timeout:20s}") Duration readTimeout) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.enabled = enabled;
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
    }

    /**
     * 将 Mermaid 源码渲染为 PNG。
     *
     * @param mermaid Mermaid 语法文本
     * @return PNG 字节；失败时返回 {@code null}
     */
    public byte[] renderPng(String mermaid) {
        if (!enabled || mermaid == null || mermaid.isBlank()) {
            return null;
        }
        try {
            String encoded = Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(mermaid.trim().getBytes(StandardCharsets.UTF_8));
            String url = baseUrl + "/img/" + encoded;
            byte[] png = restTemplate.getForObject(url, byte[].class);
            if (png == null || png.length == 0) {
                log.warn("Mermaid 渲染返回空 body");
                return null;
            }
            return png;
        } catch (Exception e) {
            log.warn("Mermaid 渲染失败: {}", e.getMessage());
            return null;
        }
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }
}
