package com.example.demo.service.train;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 12306 车站名与 telecode 对照表，启动后从官方 station_name.js 懒加载。
 */
@Slf4j
@Component
public class StationRegistry {

    private static final Pattern STATION_JS_PATTERN =
            Pattern.compile("var\\s+station_names\\s*=\\s*'([^']+)'");
    private static final Pattern STATION_CODE_PATTERN = Pattern.compile("^[A-Z]{3}$");

    private final RestTemplate restTemplate;
    private final String stationJsUrl;

    private volatile Map<String, String> nameToCode = Map.of();
    private volatile Map<String, String> codeToName = Map.of();
    private volatile Map<String, String> cityToCode = Map.of();
    private volatile boolean loaded;

    /**
     * @param connectTimeout 连接超时
     * @param readTimeout    读取超时
     * @param stationJsUrl   车站数据 JS 地址
     */
    @Autowired
    public StationRegistry(
            @Value("${train.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${train.http.read-timeout:PT10S}") Duration readTimeout,
            @Value("${train.station-js-url:https://kyfw.12306.cn/otn/resources/js/framework/station_name.js}")
            String stationJsUrl) {
        this(createRestTemplate(connectTimeout, readTimeout), stationJsUrl);
    }

    StationRegistry(RestTemplate restTemplate, String stationJsUrl) {
        this.restTemplate = restTemplate;
        this.stationJsUrl = stationJsUrl;
    }

    /**
     * 将用户输入的城市或站名解析为 12306 telecode。
     *
     * @param input 如「北京南」「上海」
     * @return telecode；无法解析时 empty
     */
    public Optional<String> resolveCode(String input) {
        ensureLoaded();
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        String normalized = normalizeStationName(input);
        if (STATION_CODE_PATTERN.matcher(normalized).matches()) {
            return codeToName.containsKey(normalized)
                    ? Optional.of(normalized)
                    : Optional.empty();
        }
        if (nameToCode.containsKey(normalized)) {
            return Optional.of(nameToCode.get(normalized));
        }
        return Optional.ofNullable(cityToCode.get(normalized));
    }

    /**
     * 根据 telecode 返回中文站名。
     *
     * @param code 如 VNP
     * @return 站名；未知时 empty
     */
    public Optional<String> nameOfCode(String code) {
        ensureLoaded();
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(codeToName.get(code.trim().toUpperCase()));
    }

    /**
     * 从 12306 station_name.js 文本解析并加载站名表（供测试使用）。
     *
     * @param jsContent JS 文件全文
     */
    void loadFromJs(String jsContent) {
        Matcher matcher = STATION_JS_PATTERN.matcher(jsContent);
        if (!matcher.find()) {
            throw new IllegalArgumentException("无法解析 station_name.js");
        }
        applyParsedData(parseEntries(matcher.group(1)));
        loaded = true;
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (this) {
            if (loaded) {
                return;
            }
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0");
                ResponseEntity<String> response = restTemplate.exchange(
                        stationJsUrl, HttpMethod.GET, new HttpEntity<>(headers), String.class);
                loadFromJs(response.getBody() == null ? "" : response.getBody());
                log.info("12306 车站表加载完成，共 {} 个站名", nameToCode.size());
            } catch (Exception e) {
                log.error("加载 12306 车站表失败: {}", e.getMessage());
                throw new IllegalStateException("无法加载 12306 车站数据", e);
            }
        }
    }

    private static String normalizeStationName(String input) {
        String trimmed = input.trim();
        if (trimmed.endsWith("站") && trimmed.length() > 1) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static Map<String, StationEntry> parseEntries(String raw) {
        Map<String, StationEntry> entries = new HashMap<>();
        for (String chunk : raw.split("@")) {
            if (chunk.isBlank()) {
                continue;
            }
            String[] parts = chunk.split("\\|");
            if (parts.length < 8) {
                continue;
            }
            entries.put(parts[1], new StationEntry(parts[1], parts[2], parts[7]));
        }
        return entries;
    }

    private void applyParsedData(Map<String, StationEntry> entries) {
        Map<String, String> names = new HashMap<>();
        Map<String, String> codes = new HashMap<>();
        Map<String, String> cities = new HashMap<>();
        for (StationEntry entry : entries.values()) {
            names.putIfAbsent(entry.stationName(), entry.telecode());
            codes.putIfAbsent(entry.telecode(), entry.stationName());
            if (entry.stationName().equals(entry.cityName())) {
                cities.put(entry.cityName(), entry.telecode());
            } else {
                cities.putIfAbsent(entry.cityName(), entry.telecode());
            }
        }
        this.nameToCode = Map.copyOf(names);
        this.codeToName = Map.copyOf(codes);
        this.cityToCode = Map.copyOf(cities);
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }

    private record StationEntry(String stationName, String telecode, String cityName) {
    }
}
