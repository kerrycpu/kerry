package com.example.demo.service.exchange.impl;

import com.example.demo.service.exchange.ExchangeRateOutcome;
import com.example.demo.service.exchange.ExchangeRateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * ExchangeRate-API 实现（免费，无需 Key，1500 次/月）。
 *
 * <p>接口：https://open.er-api.com/v6/latest/{baseCurrency}</p>
 */
@Slf4j
@Service
public class ErApiExchangeRateService implements ExchangeRateService {

    private static final String API_URL = "https://open.er-api.com/v6/latest/";
    private static final Map<String, String> CURRENCY_NAMES = Map.ofEntries(
            Map.entry("CNY", "人民币"),
            Map.entry("USD", "美元"),
            Map.entry("EUR", "欧元"),
            Map.entry("JPY", "日元"),
            Map.entry("GBP", "英镑"),
            Map.entry("HKD", "港币"),
            Map.entry("KRW", "韩元"),
            Map.entry("AUD", "澳元"),
            Map.entry("CAD", "加元"),
            Map.entry("SGD", "新加坡元"),
            Map.entry("THB", "泰铢"),
            Map.entry("TWD", "新台币"),
            Map.entry("RUB", "卢布"),
            Map.entry("INR", "印度卢比")
    );

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public ErApiExchangeRateService(
            ObjectMapper objectMapper,
            @Value("${exchange-rate.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${exchange-rate.http.read-timeout:PT5S}") Duration readTimeout) {
        this.objectMapper = objectMapper;
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
    }

    @Override
    public ExchangeRateOutcome convert(String from, String to, double amount) {
        String fromCur = normalizeCurrency(from);
        String toCur = normalizeCurrency(to);
        if (fromCur.equals(toCur)) {
            return ExchangeRateOutcome.success(
                    String.format(Locale.ROOT, "💱 %s → %s\n  汇率：1.0000\n  %.2f %s = %.2f %s",
                            fromCur, toCur, amount, fromCur, amount, toCur));
        }

        log.info("汇率查询: {}→{} amount={}", fromCur, toCur, amount);

        try {
            URI uri = URI.create(API_URL + fromCur);
            long started = System.nanoTime();
            String json = restTemplate.getForObject(uri, String.class);
            log.info("LATENCY stage=exchange_rate exchangeRateMs={}",
                    (System.nanoTime() - started) / 1_000_000);

            JsonNode root = objectMapper.readTree(json);
            String result = root.path("result").asText("");
            if (!"success".equals(result)) {
                String errorType = root.path("error-type").asText("");
                return ExchangeRateOutcome.failure(
                        "汇率查询失败：" + (errorType.isBlank() ? "未知错误" : errorType));
            }

            JsonNode rates = root.path("rates");
            double rate = rates.path(toCur).asDouble(0);
            if (rate <= 0) {
                return ExchangeRateOutcome.failure(
                        "未找到货币 " + toCur + " 的汇率，请检查货币代码（如 CNY、USD、EUR）");
            }

            String fromName = CURRENCY_NAMES.getOrDefault(fromCur, fromCur);
            String toName = CURRENCY_NAMES.getOrDefault(toCur, toCur);
            String updateTime = root.path("time_last_update_utc").asText("");

            double converted = amount * rate;

            StringBuilder sb = new StringBuilder();
            sb.append("💱 ").append(fromCur).append(" → ").append(toCur).append("\n");
            sb.append("  1 ").append(fromCur).append(" = ")
                    .append(String.format(Locale.ROOT, "%.4f", rate)).append(" ").append(toCur).append("\n");
            if (amount != 1) {
                sb.append("  ").append(String.format(Locale.ROOT, "%.2f", amount))
                        .append(" ").append(fromName).append(" = ")
                        .append(String.format(Locale.ROOT, "%.2f", converted))
                        .append(" ").append(toName).append("\n");
            }
            if (!updateTime.isBlank()) {
                sb.append("  更新时间：").append(updateTime);
            }

            return ExchangeRateOutcome.success(sb.toString().trim());
        } catch (Exception e) {
            log.warn("汇率查询失败: {}", e.getMessage());
            return ExchangeRateOutcome.failure("汇率查询暂时不可用：" + e.getMessage());
        }
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) return "USD";
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }
}
