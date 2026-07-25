package com.example.demo.service.express.impl;

import com.example.demo.service.express.ExpressOutcome;
import com.example.demo.service.express.ExpressService;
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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 天聚数行快递物流查询 API 实现。
 *
 * <p>申请接口即送 200 次试用，支持自动识别单号；顺丰、中通等需传手机后四位。</p>
 *
 * @see <a href="https://www.tianapi.com/apiview/152">天聚数行快递物流查询</a>
 */
@Slf4j
@Service
public class TianExpressService implements ExpressService {

    private static final String DEFAULT_API_URL = "https://apis.tianapi.com/kuaidi/index";

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String apiUrl;
    private final RestTemplate restTemplate;

    /**
     * Spring 注入构造函数。
     */
    @Autowired
    public TianExpressService(
            ObjectMapper objectMapper,
            @Value("${tian.api.key:}") String apiKey,
            @Value("${express.tianapi.url:" + DEFAULT_API_URL + "}") String apiUrl,
            @Value("${express.http.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${express.http.read-timeout:PT8S}") Duration readTimeout) {
        this(objectMapper, apiKey, apiUrl, createRestTemplate(connectTimeout, readTimeout));
    }

    /**
     * 测试用构造函数。
     */
    TianExpressService(
            ObjectMapper objectMapper,
            String apiKey,
            String apiUrl,
            RestTemplate restTemplate) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.apiUrl = apiUrl;
        this.restTemplate = restTemplate;
    }

    @Override
    public ExpressOutcome track(String trackingNo, String company, String phoneTail) {
        if (apiKey.isBlank()) {
            return ExpressOutcome.failure("快递服务未配置，请在 .env 设置 TIAN_API_KEY");
        }
        if (trackingNo == null || trackingNo.isBlank()) {
            return ExpressOutcome.failure("请输入快递单号");
        }
        String normalizedNo = trackingNo.trim();
        log.info("快递查询：单号={} company={}", normalizedNo, blankToDash(company));

        try {
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(apiUrl)
                    .queryParam("key", apiKey)
                    .queryParam("number", normalizedNo);
            String companyCode = TianCompanyCodes.normalize(company);
            if (!companyCode.isBlank()) {
                builder.queryParam("company", companyCode);
            }
            String tail = normalizePhoneTail(phoneTail);
            if (!tail.isBlank()) {
                builder.queryParam("senderphone", tail);
            }
            URI uri = builder.build().encode().toUri();

            long started = System.nanoTime();
            String json;
            try {
                json = restTemplate.getForObject(uri, String.class);
            } finally {
                log.info("LATENCY stage=express_tianapi_http expressTianapiHttpMs={}",
                        (System.nanoTime() - started) / 1_000_000);
            }

            return parseResponse(objectMapper.readTree(json), normalizedNo);
        } catch (Exception e) {
            log.error("快递查询失败：{}", e.getClass().getSimpleName());
            return ExpressOutcome.failure("快递查询服务暂时不可用，请稍后重试");
        }
    }

    private ExpressOutcome parseResponse(JsonNode root, String trackingNo) {
        int code = root.path("code").asInt(-1);
        String msg = root.path("msg").asText("");
        if (code != 200) {
            return ExpressOutcome.failure(mapApiError(code, msg));
        }

        JsonNode result = root.path("result");
        if (result.isMissingNode() || result.isNull()) {
            return ExpressOutcome.failure(msg.isBlank() ? "查询失败" : msg);
        }

        JsonNode listNode = result.path("list");
        String kuaidiName = result.path("kuaidiname").asText("");
        String enName = result.path("enkuaidiname").asText("");
        int status = result.path("status").asInt(-1);
        String telephone = result.path("telephone").asText("");

        StringBuilder sb = new StringBuilder();
        sb.append("快递公司：")
                .append(kuaidiName.isBlank() ? TianCompanyCodes.displayName(enName) : kuaidiName);
        if (!enName.isBlank()) {
            sb.append("（").append(enName).append("）");
        }
        sb.append("\n单号：").append(trackingNo)
                .append("\n状态：").append(mapStatus(status));
        if (!telephone.isBlank()) {
            sb.append("\n客服电话：").append(telephone);
        }

        if (!listNode.isArray() || listNode.isEmpty()) {
            sb.append("\n\n暂无物流轨迹");
            return ExpressOutcome.success(sb.toString().trim());
        }

        List<JsonNode> items = new ArrayList<>();
        listNode.forEach(items::add);
        items.sort(Comparator.comparing(
                node -> node.path("time").asText(""),
                Comparator.reverseOrder()));

        sb.append("\n\n物流轨迹（最新在前）：\n");
        for (JsonNode trace : items) {
            sb.append("- ")
                    .append(trace.path("time").asText("未知时间"));
            String address = trace.path("address").asText("");
            if (!address.isBlank()) {
                sb.append(" | ").append(address);
            }
            sb.append(" | ")
                    .append(trace.path("content").asText("无描述"))
                    .append('\n');
        }
        return ExpressOutcome.success(sb.toString().trim());
    }

    private static String mapApiError(int code, String msg) {
        String detail = switch (code) {
            case 150 -> "可用次数不足，请在天聚数行控制台充值或购买天豆";
            case 160 -> "请先在 https://www.tianapi.com/apiview/152 申请快递物流查询接口";
            case 230, 240 -> "API Key 无效，请检查 TIAN_API_KEY";
            case 270, 280 -> msg.isBlank() ? "参数错误，请检查单号或快递公司" : msg;
            case 250 -> "未查到物流信息，请确认单号是否正确";
            default -> msg.isBlank() ? "快递查询失败（错误码 " + code + "）" : msg;
        };
        return detail;
    }

    private static String mapStatus(int status) {
        return switch (status) {
            case 0 -> "无记录";
            case 1 -> "已揽件";
            case 2 -> "运输中";
            case 3 -> "派送中";
            case 4 -> "已签收";
            case 5 -> "用户拒签";
            case 6 -> "疑难件";
            case 7 -> "无效单";
            case 8 -> "超时单";
            case 9 -> "签收失败";
            case 10 -> "退回";
            case 11 -> "转投";
            case 12 -> "待签收";
            default -> status < 0 ? "未知" : "状态码 " + status;
        };
    }

    private static String normalizePhoneTail(String phoneTail) {
        if (phoneTail == null || phoneTail.isBlank()) {
            return "";
        }
        String digits = phoneTail.replaceAll("\\D", "");
        if (digits.length() >= 4) {
            return digits.substring(digits.length() - 4);
        }
        return digits;
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value.trim();
    }

    private static RestTemplate createRestTemplate(
            Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }

    /**
     * 天聚数行物流公司编码与中文别名映射。
     */
    static final class TianCompanyCodes {

        private static final Map<String, String> ALIASES = Map.ofEntries(
                Map.entry("sto", "shentong"),
                Map.entry("shentong", "shentong"),
                Map.entry("申通", "shentong"),
                Map.entry("申通快递", "shentong"),
                Map.entry("yto", "yuantong"),
                Map.entry("yuantong", "yuantong"),
                Map.entry("圆通", "yuantong"),
                Map.entry("圆通速递", "yuantong"),
                Map.entry("sf", "shunfeng"),
                Map.entry("shunfeng", "shunfeng"),
                Map.entry("顺丰", "shunfeng"),
                Map.entry("顺丰速运", "shunfeng"),
                Map.entry("zto", "zhongtong"),
                Map.entry("zhongtong", "zhongtong"),
                Map.entry("中通", "zhongtong"),
                Map.entry("中通快递", "zhongtong"),
                Map.entry("yd", "yunda"),
                Map.entry("yunda", "yunda"),
                Map.entry("韵达", "yunda"),
                Map.entry("韵达快递", "yunda"),
                Map.entry("htky", "huitong"),
                Map.entry("huitong", "huitong"),
                Map.entry("huitongkuaidi", "huitong"),
                Map.entry("best", "huitong"),
                Map.entry("百世", "huitong"),
                Map.entry("百世快递", "huitong"),
                Map.entry("百世汇通", "huitong"),
                Map.entry("ttkdex", "tiantian"),
                Map.entry("tiantian", "tiantian"),
                Map.entry("天天", "tiantian"),
                Map.entry("天天快递", "tiantian"),
                Map.entry("ems", "ems"),
                Map.entry("邮政", "ems"),
                Map.entry("中国邮政", "ems"),
                Map.entry("jd", "jd"),
                Map.entry("京东", "jd"),
                Map.entry("京东快递", "jd"),
                Map.entry("jt", "jt"),
                Map.entry("jtexpress", "jt"),
                Map.entry("极兔", "jt"),
                Map.entry("极兔速递", "jt")
        );

        private TianCompanyCodes() {}

        static String normalize(String raw) {
            if (raw == null || raw.isBlank()) {
                return "";
            }
            String trimmed = raw.trim();
            String mapped = ALIASES.get(trimmed.toLowerCase(Locale.ROOT));
            if (mapped != null) {
                return mapped;
            }
            mapped = ALIASES.get(trimmed);
            if (mapped != null) {
                return mapped;
            }
            return trimmed.toLowerCase(Locale.ROOT);
        }

        static String displayName(String code) {
            if (code == null || code.isBlank()) {
                return "未知";
            }
            return switch (code.toLowerCase(Locale.ROOT)) {
                case "shentong" -> "申通";
                case "yuantong" -> "圆通";
                case "shunfeng" -> "顺丰";
                case "zhongtong" -> "中通";
                case "yunda" -> "韵达";
                case "huitong" -> "百世汇通";
                case "tiantian" -> "天天";
                case "ems" -> "EMS";
                case "jd" -> "京东";
                case "jt" -> "极兔";
                default -> code;
            };
        }
    }
}
