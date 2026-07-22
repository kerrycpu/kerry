package com.example.demo.service.speech.tts;

import com.example.demo.service.speech.baidu.BaiduAccessTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 百度语音合成（TTS）实现。
 *
 * <p>调用百度 text2audio 接口，输出 MP3 格式音频。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BaiduVoiceSynthesisService implements VoiceSynthesisService {

    private static final String TTS_URL = "https://tsn.baidu.com/text2audio";

    private final BaiduAccessTokenProvider tokenProvider;
    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * {@inheritDoc}
     */
    @Override
    /** ReplyService → 此方法 → POST 百度 text2audio → 返回 MP3 字节 */
    /** ReplyService → 此方法 → POST 百度 /text2audio（aue=3 输出 MP3）→ 返回 MP3 字节 */
    public Optional<SynthesizedVoice> synthesize(String text, TtsOptions options) {
        if (text == null || text.isBlank()) return Optional.empty();
        if (!tokenProvider.isConfigured()) { log.warn("语音合成未配置"); return Optional.empty(); }

        long started = System.nanoTime();
        try {
            MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
            body.add("tex", text);
            body.add("tok", tokenProvider.getAccessToken());
            body.add("cuid", "wechat-bot");
            body.add("ctp", "1");
            body.add("lan", "zh");
            body.add("aue", "3");
            body.add("per", String.valueOf(options.per()));
            body.add("spd", String.valueOf(options.speed()));
            body.add("pit", String.valueOf(options.pitch()));
            body.add("vol", String.valueOf(options.volume()));

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            ResponseEntity<byte[]> response = restTemplate.exchange(
                    TTS_URL, HttpMethod.POST,
                    new HttpEntity<>(body, headers), byte[].class);

            byte[] mp3 = response.getBody();
            if (mp3 == null || mp3.length == 0) { log.error("语音合成返回空音频"); return Optional.empty(); }
            if (looksLikeJsonError(mp3)) {
                log.error("语音合成 API 错误: {}", new String(mp3, StandardCharsets.UTF_8));
                return Optional.empty();
            }

            log.info("语音合成成功: {} 字, mp3={} 字节, per={}", text.length(), mp3.length, options.per());
            return Optional.of(SynthesizedVoice.mp3(mp3));

        } catch (Exception e) {
            log.error("语音合成失败: {}", e.getMessage(), e);
            return Optional.empty();
        } finally {
            log.info("LATENCY stage=tts ttsMs={} textLength={} per={}",
                    elapsedMillis(started), text.length(), options.per());
        }
    }

    /** 判断响应体是否为 JSON 错误（而非 MP3 二进制）。 */
    private boolean looksLikeJsonError(byte[] audio) { return audio.length > 0 && audio[0] == '{'; }

    /** 计算自 startedNanos 起的毫秒耗时。 */
    private long elapsedMillis(long startedNanos) { return (System.nanoTime() - startedNanos) / 1_000_000; }
}
