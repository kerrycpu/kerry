package com.example.demo.service.horoscope.impl;

import com.example.demo.service.horoscope.HoroscopeOutcome;
import com.example.demo.service.horoscope.HoroscopeService;
import com.example.demo.service.horoscope.ZodiacSign;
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
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 极速数据星座运势 API 实现。
 *
 * @see <a href="https://www.jisuapi.com/api/astro/">极速数据星座运势</a>
 */
@Slf4j
@Service
public class JisuHoroscopeService implements HoroscopeService {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final String API_URL = "https://api.jisuapi.com/astro/fortune";

    private static final Map<String, String> TYPE_LABELS = Map.of(
            "today", "今日运势",
            "tomorrow", "明日运势",
            "week", "本周运势",
            "month", "本月运势",
            "year", "本年运势"
    );

    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String appKey;
    private final Duration cacheTtl;
    private final RestTemplate restTemplate;
    private final Map<String, CachedFortune> cache = new ConcurrentHashMap<>();

    /**
     * Spring 注入构造函数。
     */
    @Autowired
    public JisuHoroscopeService(
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${jisu.api.key:}") String appKey,
            @Value("${horoscope.cache.ttl:PT30M}") Duration cacheTtl,
            @Value("${horoscope.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${horoscope.http.read-timeout:PT5S}") Duration readTimeout) {
        this(objectMapper, clock, appKey, cacheTtl,
                createRestTemplate(connectTimeout, readTimeout));
    }

    /**
     * 测试用构造函数。
     */
    JisuHoroscopeService(
            ObjectMapper objectMapper,
            Clock clock,
            String appKey,
            Duration cacheTtl,
            RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.appKey = appKey;
        this.cacheTtl = cacheTtl;
        this.restTemplate = restTemplate;
    }

    @Override
    public HoroscopeOutcome query(String sign, String birthDate, String type) {
        String normalizedType = normalizeType(type);
        if (normalizedType == null) {
            return HoroscopeOutcome.failure("type 仅支持 today、tomorrow、week、month、year");
        }

        Optional<Integer> astroid = ZodiacSign.resolveAstroid(sign, birthDate);
        if (astroid.isEmpty()) {
            return HoroscopeOutcome.failure("请提供星座名（如 白羊座）或 birth_date（yyyy-MM-dd）");
        }

        if (appKey == null || appKey.isBlank()) {
            return HoroscopeOutcome.failure("星座服务未配置，请设置 JISU_API_KEY");
        }

        int id = astroid.get();
        String today = LocalDate.now(clock.withZone(SHANGHAI)).toString();
        String cacheKey = id + ":" + today;

        CachedFortune cached = cache.get(cacheKey);
        if (cached != null && !cached.isExpired(clock.millis(), cacheTtl)) {
            log.info("星座运势缓存命中：{}", ZodiacSign.displayName(id));
            return formatFortune(cached.root(), id, normalizedType);
        }

        log.info("星座运势查询：{} type={}", ZodiacSign.displayName(id), normalizedType);
        try {
            URI uri = UriComponentsBuilder.fromUriString(API_URL)
                    .queryParam("appkey", appKey)
                    .queryParam("astroid", id)
                    .queryParam("date", today)
                    .build()
                    .encode()
                    .toUri();

            long started = System.nanoTime();
            String json;
            try {
                json = restTemplate.getForObject(uri, String.class);
            } finally {
                log.info("LATENCY stage=horoscope_http horoscopeHttpMs={}",
                        (System.nanoTime() - started) / 1_000_000);
            }

            JsonNode root = objectMapper.readTree(json);
            int status = root.path("status").asInt(-1);
            if (status != 0) {
                String msg = root.path("msg").asText("查询失败");
                return HoroscopeOutcome.failure(msg);
            }

            JsonNode result = root.path("result");
            cache.put(cacheKey, new CachedFortune(result, clock.millis()));
            return formatFortune(result, id, normalizedType);
        } catch (Exception e) {
            log.error("星座运势查询失败：{}", e.getClass().getSimpleName());
            return HoroscopeOutcome.failure("星座运势服务暂时不可用，请稍后重试");
        }
    }

    private HoroscopeOutcome formatFortune(JsonNode result, int astroid, String type) {
        String label = TYPE_LABELS.getOrDefault(type, type);
        JsonNode period = result.path(type);
        String body = pickFortuneText(result, type);
        if (body.isBlank()) {
            return HoroscopeOutcome.failure("未获取到「" + label + "」内容");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("星座：").append(result.path("astroname").asText(ZodiacSign.displayName(astroid)));
        String date = period.isObject()
                ? period.path("date").asText("")
                : result.path("date").asText("");
        if (!date.isBlank()) {
            sb.append("\n日期：").append(date);
        }
        sb.append("\n").append(label).append("：\n").append(body.trim());

        JsonNode details = period.isObject() ? period : result;
        appendOptionalLine(sb, "综合", details.path("summary"));
        appendOptionalLine(sb, "爱情", details.path("love"));
        appendOptionalLine(sb, "财运", details.path("money"));
        appendOptionalLine(sb, "事业", details.path("career"));
        appendOptionalLine(sb, "健康", details.path("health"));
        appendOptionalLine(sb, "求职", details.path("job"));
        appendOptionalLine(sb, "幸运色", details.path("color"));
        appendOptionalLine(sb, "幸运数字", details.path("number"));
        appendOptionalLine(sb, "贵人星座", details.path("star"));

        return HoroscopeOutcome.success(sb.toString().trim());
    }

    private static String pickFortuneText(JsonNode result, String type) {
        JsonNode period = result.path(type);
        if (period.isMissingNode() || period.isNull()) {
            return "";
        }
        if (period.isTextual()) {
            String value = period.asText("");
            if (!value.isBlank()) {
                return value;
            }
            return "today".equals(type) ? result.path("summary").asText("") : "";
        }
        if (period.isObject()) {
            return formatPeriodObject(period, type);
        }
        return "";
    }

    private static String formatPeriodObject(JsonNode period, String type) {
        String presummary = period.path("presummary").asText("");
        if (!presummary.isBlank()) {
            return presummary;
        }
        String summary = period.path("summary").asText("");
        if (!summary.isBlank() && summary.length() > 2) {
            return summary;
        }
        return switch (type) {
            case "week" -> joinParts(period, "job", "money", "career", "love", "health");
            case "month", "year" -> joinParts(period, "summary", "money", "career", "love", "health");
            default -> summary;
        };
    }

    private static String joinParts(JsonNode node, String... fields) {
        StringBuilder sb = new StringBuilder();
        for (String field : fields) {
            String value = node.path(field).asText("");
            if (value.isBlank()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(value.trim());
        }
        return sb.toString();
    }

    private static void appendOptionalLine(StringBuilder sb, String label, JsonNode value) {
        if (value.isTextual() && !value.asText().isBlank()) {
            sb.append('\n').append(label).append("：").append(value.asText().trim());
        }
    }

    private static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return "today";
        }
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        return TYPE_LABELS.containsKey(normalized) ? normalized : null;
    }

    private static RestTemplate createRestTemplate(
            Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }

    private record CachedFortune(JsonNode root, long createdAtMillis) {
        private boolean isExpired(long now, Duration ttl) {
            return now - createdAtMillis >= ttl.toMillis();
        }
    }
}
