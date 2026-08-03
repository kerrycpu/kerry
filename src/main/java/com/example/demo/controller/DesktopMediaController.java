package com.example.demo.controller;

import com.example.demo.desktop.DesktopTtsRequest;
import com.example.demo.service.speech.asr.SpeechService;
import com.example.demo.service.speech.tts.SynthesizedVoice;
import com.example.demo.service.speech.tts.TtsOptions;
import com.example.demo.service.speech.tts.VoiceSynthesisService;
import com.example.demo.service.speech.voice.VoiceCatalog;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

/**
 * 桌面端媒体接口：语音输入识别（ASR）与按需语音播放（TTS）。
 *
 * <p>薄适配层，识别/合成逻辑分别复用 {@link SpeechService} 与 {@link VoiceSynthesisService}。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/desktop")
public class DesktopMediaController {

    /** 百度 ASR PCM 编码类型（encode_type=2）。 */
    private static final int ENCODE_TYPE_PCM = 2;

    /** 桌面端录音采样率（前端 AudioContext 指定 16kHz mono）。 */
    private static final int SAMPLE_RATE_16K = 16000;

    /** 百度 text2audio 单次文本上限约 1024 字节，留余量截断。 */
    private static final int MAX_TTS_CHARS = 500;

    /** 单次录音上限 2MB（16kHz PCM 约 60 秒）。 */
    private static final int MAX_ASR_BYTES = 2 * 1024 * 1024;

    private final SpeechService speechService;
    private final VoiceSynthesisService voiceSynthesisService;
    private final VoiceCatalog voiceCatalog;

    public DesktopMediaController(SpeechService speechService,
                                  VoiceSynthesisService voiceSynthesisService,
                                  VoiceCatalog voiceCatalog) {
        this.speechService = speechService;
        this.voiceSynthesisService = voiceSynthesisService;
        this.voiceCatalog = voiceCatalog;
    }

    /**
     * 语音识别：将 16kHz 16bit mono PCM 转为文字。
     *
     * @param pcm 原始 PCM 二进制
     * @return {@code {"text": "识别结果"}}；识别失败或未配置时 text 为空串
     */
    @PostMapping(value = "/asr", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Map<String, String>> asr(@RequestBody byte[] pcm) {
        if (pcm == null || pcm.length == 0) {
            return ResponseEntity.badRequest().body(Map.of("text", ""));
        }
        if (pcm.length > MAX_ASR_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("text", ""));
        }
        String text = speechService.recognize(pcm, ENCODE_TYPE_PCM, SAMPLE_RATE_16K);
        return ResponseEntity.ok(Map.of("text", text == null ? "" : text));
    }

    /**
     * 语音合成：将文字转为 MP3 供前端播放。
     *
     * @param request 待朗读文字（超长截断）
     * @return MP3 二进制（audio/mpeg）；TTS 未配置或合成失败返回 503
     */
    @PostMapping(value = "/tts", produces = "audio/mpeg")
    public ResponseEntity<byte[]> tts(@RequestBody DesktopTtsRequest request) {
        if (request == null || request.text() == null || request.text().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        String text = request.text().length() > MAX_TTS_CHARS
                ? request.text().substring(0, MAX_TTS_CHARS)
                : request.text();
        TtsOptions options = TtsOptions.of(voiceCatalog.defaultProfile(), 5, 5, 5);
        Optional<SynthesizedVoice> voice = voiceSynthesisService.synthesize(text, options);
        if (voice.isEmpty()) {
            log.warn("桌面端 TTS 合成失败或未配置");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/mpeg"))
                .body(voice.get().bytes());
    }
}
