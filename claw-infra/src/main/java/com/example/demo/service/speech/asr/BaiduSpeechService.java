package com.example.demo.service.speech.asr;

import com.example.demo.service.speech.baidu.BaiduAccessTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 百度语音识别（ASR）实现。
 *
 * <p>调用百度 vop API，将 AMR/PCM 语音转为文字。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BaiduSpeechService implements SpeechService {

    private static final String ASR_URL = "https://vop.baidu.com/server_api";

    private final BaiduAccessTokenProvider tokenProvider;
    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * {@inheritDoc}
     */
    @Override
    /** SpeechRecognitionTool → 此方法 → 微信编码转百度格式 → base64 编码语音 → POST 百度 server_api → 返回文字 */
    public String recognize(byte[] voiceBytes, int encodeType, int sampleRate) {
        if (!tokenProvider.isConfigured()) {
            log.warn("语音识别未配置");
            return "";
        }

        String format = switch (encodeType) {
            case 0 -> "amr";
            case 2 -> "pcm";
            default -> {
                log.error("不支持的语音编码类型: {}", encodeType);
                yield null;
            }
        };
        if (format == null) return "";

        try {
            String token = tokenProvider.getAccessToken();
            String base64 = Base64.getEncoder().encodeToString(voiceBytes);
            Map<String, Object> body = Map.of(
                    "format", format,
                    "rate", sampleRate,
                    "channel", 1,
                    "cuid", "wechat-bot",
                    "token", token,
                    "speech", base64,
                    "len", voiceBytes.length);

            log.info("语音识别请求: format={}, rate={}, 大小={}KB",
                    format, sampleRate, voiceBytes.length / 1024);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

            ResponseEntity<Map> response = restTemplate.postForEntity(ASR_URL, request, Map.class);
            return extractResult(response.getBody());

        } catch (Exception e) {
            log.error("语音识别失败: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 从百度 ASR 响应 JSON 中提取识别文字。
     *
     * @param body API 响应体
     * @return 识别文字；错误或空结果时返回空字符串
     */
    @SuppressWarnings("unchecked")
    private String extractResult(Map<String, Object> body) {
        if (body == null) return "";

        Integer errNo = (Integer) body.get("err_no");
        if (errNo != null && errNo != 0) {
            log.error("语音识别 API 错误: err_no={}, msg={}", errNo, body.get("err_msg"));
            return "";
        }

        List<String> result = (List<String>) body.get("result");
        if (result == null || result.isEmpty()) return "";

        String text = String.join("", result);
        log.info("语音识别: {} 字", text.length());
        return text;
    }
}
