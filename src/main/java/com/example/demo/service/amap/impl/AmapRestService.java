package com.example.demo.service.amap.impl;

import com.example.demo.service.amap.AmapOutcome;
import com.example.demo.service.amap.AmapService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 高德地图 Web 服务 API 实现。
 *
 * @see <a href="https://lbs.amap.com/api/webservice/summary">高德 Web 服务</a>
 */
@Slf4j
@Service
public class AmapRestService implements AmapService {

    private static final String BASE = "https://restapi.amap.com";
    private static final Pattern COORD = Pattern.compile("^-?\\d+(\\.\\d+)?,-?\\d+(\\.\\d+)?$");

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final RestTemplate restTemplate;

    @Autowired
    public AmapRestService(
            ObjectMapper objectMapper,
            @Value("${amap.api.key:}") String apiKey,
            @Value("${amap.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${amap.http.read-timeout:PT5S}") Duration readTimeout) {
        this(objectMapper, apiKey, createRestTemplate(connectTimeout, readTimeout));
    }

    AmapRestService(ObjectMapper objectMapper, String apiKey, RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.restTemplate = restTemplate;
    }

    @Override
    public AmapOutcome searchPoi(String keywords, String city, int limit) {
        if (isBlank(keywords)) {
            return AmapOutcome.failure("请输入搜索关键词");
        }
        AmapOutcome keyCheck = requireKey();
        if (keyCheck != null) {
            return keyCheck;
        }

        int pageSize = clamp(limit, 1, 10);
        log.info("高德 POI 搜索：{} city={}", keywords.trim(), blankToDash(city));

        UriComponentsBuilder uri = UriComponentsBuilder
                .fromUriString(BASE + "/v3/place/text")
                .queryParam("key", apiKey)
                .queryParam("keywords", keywords.trim())
                .queryParam("offset", pageSize)
                .queryParam("page", 1)
                .queryParam("extensions", "base");
        if (!isBlank(city)) {
            uri.queryParam("city", city.trim());
            uri.queryParam("citylimit", "true");
        }

        return executeFormatted("poi_search_http", uri.build().encode().toUri(), root -> {
            JsonNode pois = root.path("pois");
            if (!pois.isArray() || pois.isEmpty()) {
                return AmapOutcome.success("未找到与 \"" + keywords.trim() + "\" 相关的地点");
            }
            StringBuilder sb = new StringBuilder();
            sb.append("搜索 \"").append(keywords.trim()).append("\" 的结果（共 ")
                    .append(pois.size()).append(" 条）：\n\n");
            for (JsonNode poi : pois) {
                appendPoi(sb, poi);
                sb.append('\n');
            }
            return AmapOutcome.success(sb.toString().trim());
        });
    }

    @Override
    public AmapOutcome geocode(String address, String city) {
        if (isBlank(address)) {
            return AmapOutcome.failure("请输入地址");
        }
        AmapOutcome keyCheck = requireKey();
        if (keyCheck != null) {
            return keyCheck;
        }

        log.info("高德地理编码：{} city={}", address.trim(), blankToDash(city));

        UriComponentsBuilder uri = UriComponentsBuilder
                .fromUriString(BASE + "/v3/geocode/geo")
                .queryParam("key", apiKey)
                .queryParam("address", address.trim());
        if (!isBlank(city)) {
            uri.queryParam("city", city.trim());
        }

        return executeFormatted("amap_geocode_http", uri.build().encode().toUri(), root -> {
            JsonNode geocodes = root.path("geocodes");
            if (!geocodes.isArray() || geocodes.isEmpty()) {
                return AmapOutcome.success("未解析到地址 \"" + address.trim() + "\" 的坐标");
            }
            JsonNode first = geocodes.get(0);
            String formatted = first.path("formatted_address").asText(address.trim());
            String location = first.path("location").asText("");
            String level = first.path("level").asText("");
            StringBuilder sb = new StringBuilder();
            sb.append("地址：").append(formatted).append('\n');
            if (!location.isBlank()) {
                sb.append("坐标：").append(location).append('\n');
            }
            if (!level.isBlank()) {
                sb.append("匹配级别：").append(level);
            }
            return AmapOutcome.success(sb.toString().trim());
        });
    }

    @Override
    public AmapOutcome drivingRoute(String origin, String destination) {
        if (isBlank(origin) || isBlank(destination)) {
            return AmapOutcome.failure("请输入起点和终点");
        }
        AmapOutcome keyCheck = requireKey();
        if (keyCheck != null) {
            return keyCheck;
        }

        String originCoord = resolveLocation(origin);
        if (originCoord == null) {
            return AmapOutcome.failure("无法解析起点位置：" + origin.trim());
        }
        String destCoord = resolveLocation(destination);
        if (destCoord == null) {
            return AmapOutcome.failure("无法解析终点位置：" + destination.trim());
        }

        log.info("高德驾车路线：{} -> {}", originCoord, destCoord);

        URI uri = UriComponentsBuilder
                .fromUriString(BASE + "/v3/direction/driving")
                .queryParam("key", apiKey)
                .queryParam("origin", originCoord)
                .queryParam("destination", destCoord)
                .build()
                .encode()
                .toUri();

        return executeFormatted("amap_route_http", uri, root -> {
            JsonNode path = root.path("route").path("paths").path(0);
            if (path.isMissingNode() || path.isNull()) {
                return AmapOutcome.success("未找到可行驾车路线");
            }
            long distanceM = path.path("distance").asLong(0);
            long durationS = path.path("duration").asLong(0);
            StringBuilder sb = new StringBuilder();
            sb.append("起点：").append(origin.trim()).append('\n');
            sb.append("终点：").append(destination.trim()).append('\n');
            sb.append("距离：").append(formatDistance(distanceM)).append('\n');
            sb.append("预计用时：").append(formatDuration(durationS)).append('\n');

            JsonNode steps = path.path("steps");
            if (steps.isArray() && !steps.isEmpty()) {
                sb.append("\n主要路段：\n");
                int count = 0;
                for (JsonNode step : steps) {
                    if (count >= 5) {
                        sb.append("…（更多路段略）");
                        break;
                    }
                    String instruction = step.path("instruction").asText("").replaceAll("<[^>]+>", "");
                    if (!instruction.isBlank()) {
                        sb.append(count + 1).append(". ").append(instruction).append('\n');
                        count++;
                    }
                }
            }
            return AmapOutcome.success(sb.toString().trim());
        });
    }

    private String resolveLocation(String value) {
        String trimmed = value.trim();
        if (COORD.matcher(trimmed).matches()) {
            return trimmed;
        }
        AmapOutcome geocoded = geocode(trimmed, "");
        if (!geocoded.ok()) {
            return null;
        }
        for (String line : geocoded.text().split("\n")) {
            if (line.startsWith("坐标：")) {
                return line.substring("坐标：".length()).trim();
            }
        }
        return null;
    }

    private AmapOutcome requireKey() {
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("高德 API Key 未配置");
            return AmapOutcome.failure("高德地图未配置，请设置 AMAP_API_KEY");
        }
        return null;
    }

    private AmapOutcome executeFormatted(
            String latencyStage, URI uri, ResponseFormatter formatter) {
        long httpStarted = System.nanoTime();
        try {
            String body = restTemplate.getForObject(uri, String.class);
            log.info("LATENCY stage={} amapHttpMs={}",
                    latencyStage, (System.nanoTime() - httpStarted) / 1_000_000);

            JsonNode root = objectMapper.readTree(body);
            if (!"1".equals(root.path("status").asText())) {
                String info = root.path("info").asText("高德 API 返回失败");
                log.warn("高德 API 失败：{}", info);
                return AmapOutcome.failure(mapApiError(info));
            }
            return formatter.format(root);
        } catch (Exception e) {
            log.warn("高德 API 调用异常: {}", e.getMessage());
            return AmapOutcome.failure("高德地图暂时不可用，请稍后再试");
        }
    }

    private static void appendPoi(StringBuilder sb, JsonNode poi) {
        sb.append("名称：").append(poi.path("name").asText("未知")).append('\n');
        String address = poi.path("address").asText("");
        if (!address.isBlank()) {
            sb.append("地址：").append(address).append('\n');
        }
        String cityName = poi.path("cityname").asText("");
        if (!cityName.isBlank()) {
            sb.append("城市：").append(cityName).append('\n');
        }
        String type = poi.path("type").asText("");
        if (!type.isBlank()) {
            sb.append("类型：").append(type).append('\n');
        }
        String location = poi.path("location").asText("");
        if (!location.isBlank()) {
            sb.append("坐标：").append(location);
        }
    }

    private static String mapApiError(String info) {
        if (info.contains("INVALID_USER_KEY") || info.contains("USERKEY_PLAT_NOMATCH")) {
            return "高德 Key 无效或类型不匹配，请使用 Web 服务 Key";
        }
        if (info.contains("DAILY_QUERY_OVER_LIMIT")) {
            return "高德 API 今日调用量已用尽";
        }
        return info;
    }

    private static String formatDistance(long meters) {
        if (meters >= 1000) {
            return String.format("%.1f 公里", meters / 1000.0);
        }
        return meters + " 米";
    }

    private static String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours > 0) {
            return hours + " 小时 " + minutes + " 分钟";
        }
        return minutes + " 分钟";
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToDash(String value) {
        return isBlank(value) ? "-" : value.trim();
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }

    @FunctionalInterface
    private interface ResponseFormatter {
        AmapOutcome format(JsonNode root);
    }
}
