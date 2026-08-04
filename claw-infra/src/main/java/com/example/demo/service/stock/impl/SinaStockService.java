package com.example.demo.service.stock.impl;

import com.example.demo.service.stock.StockOutcome;
import com.example.demo.service.stock.StockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.RequestEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.Map;

/**
 * 新浪财经股票行情实现（免费，无需 Key）。
 *
 * <p>接口：http://hq.sinajs.cn/list=&lt;代码&gt;
 * 返回 GBK 编码的 JS 变量格式。</p>
 */
@Slf4j
@Service
public class SinaStockService implements StockService {

    private static final String API_URL = "https://hq.sinajs.cn/list=";
    private static final Map<String, String> NAME_TO_CODE = Map.ofEntries(
            Map.entry("茅台", "sh600519"),
            Map.entry("贵州茅台", "sh600519"),
            Map.entry("腾讯", "hk00700"),
            Map.entry("阿里", "hk09988"),
            Map.entry("阿里巴巴", "hk09988"),
            Map.entry("比亚迪", "sz002594"),
            Map.entry("宁德时代", "sz300750"),
            Map.entry("宁德", "sz300750"),
            Map.entry("平安银行", "sz000001"),
            Map.entry("招商银行", "sh600036"),
            Map.entry("上证指数", "sh000001"),
            Map.entry("上证", "sh000001"),
            Map.entry("深证成指", "sz399001"),
            Map.entry("深证", "sz399001"),
            Map.entry("创业板指", "sz399006"),
            Map.entry("创业板", "sz399006")
    );

    private final RestTemplate restTemplate;

    public SinaStockService(
            @Value("${stock.http.connect-timeout:PT5S}") Duration connectTimeout,
            @Value("${stock.http.read-timeout:PT10S}") Duration readTimeout) {
        this.restTemplate = createRestTemplate(connectTimeout, readTimeout);
    }

    @Override
    public StockOutcome query(String code) {
        if (code == null || code.isBlank()) {
            return StockOutcome.failure("请输入股票代码或名称，如 茅台、sh600519");
        }

        String normalizedCode = resolveCode(code.trim());
        log.info("股票查询: {} → {}", code, normalizedCode);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.REFERER, "https://finance.sina.com.cn");
            headers.set(HttpHeaders.USER_AGENT,
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");

            URI uri = URI.create(API_URL + normalizedCode);
            RequestEntity<Void> request = RequestEntity.get(uri).headers(headers).build();

            long started = System.nanoTime();
            var response = restTemplate.exchange(request, String.class);
            log.info("LATENCY stage=stock_sina stockSinaMs={}",
                    (System.nanoTime() - started) / 1_000_000);

            String body = response.getBody();
            if (body == null || body.isBlank()) {
                return StockOutcome.failure("未获取到股票数据");
            }

            // 解码 GBK
            String decoded = new String(body.getBytes(Charset.forName("ISO-8859-1")), Charset.forName("GBK"));
            return StockOutcome.success(parseStockData(decoded, normalizedCode));
        } catch (Exception e) {
            log.warn("股票查询失败: {}", e.getMessage());
            return StockOutcome.failure("股票查询暂时不可用：" + e.getMessage());
        }
    }

    private static String resolveCode(String input) {
        String mapped = NAME_TO_CODE.get(input);
        if (mapped != null) return mapped;
        // 如果直接是代码格式如 sh600519，直接返回
        if (input.matches("^(sh|sz|bj|hk)\\d{5,6}$")) {
            return input;
        }
        // 尝试补 sh 前缀
        if (input.matches("^60\\d{4}$")) return "sh" + input;
        if (input.matches("^00\\d{4}$|^30\\d{4}$")) return "sz" + input;
        return input;
    }

    /**
     * 解析新浪返回的 hq_str_xxx="字段1,字段2,..." 格式
     */
    static String parseStockData(String body, String code) {
        // 格式: var hq_str_sh600519="贵州茅台,1845.00,1856.20,...";
        int start = body.indexOf('"');
        int end = body.lastIndexOf('"');
        if (start < 0 || end <= start) {
            return "股票 " + code + " 无数据，请检查代码是否正确";
        }
        String data = body.substring(start + 1, end);
        String[] fields = data.split(",");
        if (fields.length < 32) {
            return "股票数据格式异常（字段数=" + fields.length + "）";
        }

        String name = fields[0];
        String open = fields[1];       // 今开
        String yesterday = fields[2];  // 昨收
        String current = fields[3];    // 现价
        String high = fields[4];       // 最高
        String low = fields[5];        // 最低
        String volume = fields[8];     // 成交量（股）
        String amount = fields[9];     // 成交额（元）

        double curPrice = parseDouble(current);
        double yestPrice = parseDouble(yesterday);
        double change = curPrice - yestPrice;
        double changePct = yestPrice > 0 ? (change / yestPrice) * 100 : 0;

        String sign = change >= 0 ? "+" : "";
        String arrow = change >= 0 ? "📈" : "📉";

        long vol = parseLong(volume);
        String volDisplay = vol >= 10000 ? String.format("%.2f 万股", vol / 10000.0) : vol + " 股";

        return String.format("""
                        %s %s %s
                        现价：¥%.2f
                        涨跌：%s%.2f (%s%.2f%%)
                        今开：¥%s
                        最高：¥%s
                        最低：¥%s
                        昨收：¥%s
                        成交量：%s""",
                arrow, name, code,
                curPrice,
                sign, change, sign, changePct,
                open, high, low, yesterday,
                volDisplay);
    }

    private static double parseDouble(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0; }
    }

    private static RestTemplate createRestTemplate(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return new RestTemplate(factory);
    }
}
