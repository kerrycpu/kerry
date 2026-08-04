package com.example.demo.service.translation.impl;

import com.example.demo.service.translation.TranslationOutcome;
import com.example.demo.service.translation.TranslationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 百度翻译 API 实现（通用文本翻译标准版，5 万字符/月免费）。
 */
@Slf4j
@Service
public class BaiduTranslationService implements TranslationService {

    private static final String API_URL = "https://fanyi-api.baidu.com/api/trans/vip/translate";

    private final String appId;
    private final String secretKey;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public BaiduTranslationService(
            ObjectMapper objectMapper,
            @Value("${baidu.translation.api.app-id:}") String appId,
            @Value("${baidu.translation.api.secret:}") String secretKey,
            @Value("${baidu.translation.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${baidu.translation.http.read-timeout:PT5S}") Duration readTimeout) {
        this.objectMapper = objectMapper;
        this.appId = appId == null ? "" : appId.trim();
        this.secretKey = secretKey == null ? "" : secretKey.trim();
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
    }

    @Override
    public TranslationOutcome translate(String text, String from, String to) {
        if (appId.isBlank() || secretKey.isBlank()) {
            return TranslationOutcome.failure("百度翻译未配置，请在 application-local.properties 设置 "
                    + "baidu.translation.api.app-id 和 baidu.translation.api.secret");
        }
        String normalizedText = text == null ? "" : text.trim();
        if (normalizedText.isBlank()) {
            return TranslationOutcome.failure("请输入待翻译文本");
        }
        if (normalizedText.length() > 6000) {
            return TranslationOutcome.failure("单次翻译最多 6000 字符");
        }

        String fromLang = isBlank(from) ? "auto" : from.trim();
        String toLang = isBlank(to) ? "en" : to.trim();

        log.info("翻译: from={} to={} textLen={}", fromLang, toLang, normalizedText.length());

        try {
            String salt = String.valueOf(ThreadLocalRandom.current().nextInt(100000, 999999));
            String sign = md5(appId + normalizedText + salt + secretKey);

            URI uri = UriComponentsBuilder.fromUriString(API_URL)
                    .queryParam("q", normalizedText)
                    .queryParam("from", fromLang)
                    .queryParam("to", toLang)
                    .queryParam("appid", appId)
                    .queryParam("salt", salt)
                    .queryParam("sign", sign)
                    .build().encode().toUri();

            long started = System.nanoTime();
            String json = restTemplate.getForObject(uri, String.class);
            log.info("LATENCY stage=translation_baidu translationBaiduMs={}",
                    (System.nanoTime() - started) / 1_000_000);

            JsonNode root = objectMapper.readTree(json);
            String errorCode = root.path("error_code").asText("");
            if (!errorCode.isBlank()) {
                String errMsg = root.path("error_msg").asText("");
                String detail = mapBaiduError(errorCode, errMsg);
                log.warn("百度翻译失败: code={} msg={}", errorCode, errMsg);
                return TranslationOutcome.failure(detail);
            }

            JsonNode transResult = root.path("trans_result");
            if (!transResult.isArray() || transResult.isEmpty()) {
                return TranslationOutcome.failure("翻译结果为空");
            }

            String src = transResult.get(0).path("src").asText("");
            String dst = transResult.get(0).path("dst").asText("");

            StringBuilder sb = new StringBuilder();
            sb.append("原文：").append(src).append("\n");
            sb.append("译文（").append(toLang).append("）：").append(dst);

            return TranslationOutcome.success(sb.toString());
        } catch (Exception e) {
            log.error("翻译异常: {}", e.getMessage());
            return TranslationOutcome.failure("翻译暂时不可用：" + e.getMessage());
        }
    }

    private static String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5 算法不可用", e);
        }
    }

    private static String mapBaiduError(String code, String msg) {
        return switch (code) {
            case "52000" -> "翻译成功（不应出现此错误）";
            case "52001" -> "翻译请求超时，请重试";
            case "52002" -> "翻译系统错误，请稍后重试";
            case "52003" -> "百度翻译认证失败，请检查 APP_ID 与密钥";
            case "54000" -> "必填参数为空";
            case "54001" -> "签名错误，请检查密钥";
            case "54003" -> "访问频率受限，请稍后重试";
            case "54004" -> "账户余额不足";
            case "54005" -> "长文本翻译请求频率超限";
            case "58000" -> "客户端 IP 非法";
            case "58001" -> "不支持的语言方向";
            case "58002" -> "翻译服务已关闭";
            default -> msg.isBlank() ? "翻译失败（错误码 " + code + "）" : msg;
        };
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }
}
