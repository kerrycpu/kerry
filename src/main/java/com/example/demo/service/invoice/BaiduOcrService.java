package com.example.demo.service.invoice;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 百度增值税发票 OCR 识别与验真服务。
 *
 * <p>调用 vat_invoice 识别结构化字段；调用 vat_invoice_verification 对接税局底账库验真。
 * 验真字段兼容根节点与 {@code words_result} 两种响应形态。</p>
 */
@Slf4j
@Service
public class BaiduOcrService {

    private static final String VAT_INVOICE_URL =
            "https://aip.baidubce.com/rest/2.0/ocr/v1/vat_invoice";
    private static final String VAT_VERIFY_URL =
            "https://aip.baidubce.com/rest/2.0/ocr/v1/vat_invoice_verification";

    private final BaiduOcrTokenProvider tokenProvider;
    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String invoiceVerifyUrl;

    public BaiduOcrService(
            BaiduOcrTokenProvider tokenProvider,
            @Value("${baidu.ocr.verify-url:}") String invoiceVerifyUrl) {
        this.tokenProvider = tokenProvider;
        this.invoiceVerifyUrl = invoiceVerifyUrl;
    }

    /**
     * 识别增值税发票。
     *
     * @param imageBytes 发票图片原始字节
     * @return 结构化发票字段
     */
    public InvoiceRecord recognize(byte[] imageBytes) {
        if (!tokenProvider.isConfigured()) {
            throw new IllegalStateException("百度 OCR 未配置");
        }

        String token = tokenProvider.getAccessToken();
        String imageBase64 = Base64.getEncoder().encodeToString(imageBytes);

        // 构建 x-www-form-urlencoded 请求体
        String body = "image=" + urlEncode(imageBase64)
                + "&detect_direction=false";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        String url = VAT_INVOICE_URL + "?access_token=" + token;
        log.info("调用百度增值税发票识别 API");

        String response = restTemplate.postForObject(
                url, new HttpEntity<>(body, headers), String.class);

        return parseResponse(response);
    }

    private InvoiceRecord parseResponse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);

            // 检查是否调用成功
            if (root.has("error_code")) {
                throw new IllegalStateException("百度 OCR 错误: "
                        + root.path("error_msg").asText("未知错误"));
            }

            JsonNode words = root.path("words_result");
            Map<String, String> fields = new LinkedHashMap<>();

            // 遍历 words_result 提取所有字段（Jackson 3.x: properties()）
            for (var entry : words.properties()) {
                fields.put(entry.getKey(), entry.getValue().asText(""));
            }

            String invoiceType = field(fields, "InvoiceType");
            // 如果 InvoiceType 有分类标记，取最具体的
            if (invoiceType.contains("电子") || invoiceType.contains("普通")) {
                // keep as-is
            }

            return new InvoiceRecord(
                    field(fields, "InvoiceCode"),          // 发票代码
                    field(fields, "InvoiceNum"),            // 发票号码
                    field(fields, "InvoiceDate"),           // 开票日期
                    field(fields, "TotalAmount"),           // 不含税金额
                    field(fields, "CheckCode"),             // 校验码
                    field(fields, "SellerName"),            // 销售方名称
                    field(fields, "SellerRegisterNum"),     // 销售方纳税人识别号
                    field(fields, "PurchaserName"),         // 购买方名称
                    field(fields, "PurchaserRegisterNum"),  // 购买方纳税人识别号
                    invoiceType,
                    fields
            );
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.error("百度 OCR 响应解析失败: {}", e.getMessage());
            throw new IllegalStateException("发票识别结果解析失败: " + e.getMessage());
        }
    }

    /**
     * 调用百度发票验真 API，对接国家税务总局底账库。
     *
     * @param record OCR 识别出的发票字段
     * @return 验真结果
     */
    public VerificationResult verifyAgainstTaxBureau(InvoiceRecord record) {
        if (!tokenProvider.isConfigured()) {
            throw new IllegalStateException("百度 OCR 未配置");
        }

        String token = tokenProvider.getAccessToken();
        String invoiceType = mapInvoiceType(record.invoiceType());

        String body = "invoice_code=" + urlEncode(record.invoiceCode())
                + "&invoice_num=" + urlEncode(record.invoiceNum())
                + "&invoice_date=" + urlEncode(toVerifyDateFormat(record.invoiceDate()))
                + "&invoice_type=" + urlEncode(invoiceType)
                + "&check_code=" + urlEncode(extractLast6(record.checkCode()))
                + "&total_amount=" + urlEncode(record.totalAmount());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        String url = VAT_VERIFY_URL + "?access_token=" + token;
        log.info("调用百度发票验真 API: type={} num={}", invoiceType, record.invoiceNum());

        String response = restTemplate.postForObject(
                url, new HttpEntity<>(body, headers), String.class);

        return parseVerifyResponse(response);
    }

    /**
     * 解析百度验真 API 响应。
     *
     * <p>验真字段可能在根节点（数电票常见），也可能在 {@code words_result} 内（文档示例），
     * 两者都要读。成功判定：{@code VerifyResult=0001} 或 {@code VerifyMessage} 含「查验成功」。</p>
     *
     * @param json API 原始 JSON
     * @return 验真结果
     */
    VerificationResult parseVerifyResponse(String json) {
        try {
            log.info("百度验真 API 原始响应: {}", json.length() > 500 ? json.substring(0, 500) : json);
            JsonNode root = objectMapper.readTree(json);
            if (root.has("error_code")) {
                return new VerificationResult(false,
                        root.path("error_msg").asText("验真失败: " + root.path("error_code").asText()),
                        "", "");
            }
            JsonNode words = root.path("words_result");
            String resultCode = firstText(root, words, "VerifyResult");
            String message = firstText(root, words, "VerifyMessage");
            String frequency = firstText(root, words, "VerifyFrequency");
            String invalidSign = firstNonBlank(
                    firstText(root, words, "InvalidSign"),
                    firstText(root, words, "invalidSign"));
            boolean success = isVerifySuccess(resultCode, message);
            String detail = success
                    ? buildVerifyDetail(message, frequency, invalidSign)
                    : "验真失败: " + (message.isBlank()
                            ? (resultCode.isBlank() ? "未返回验真结果字段" : "resultCode=" + resultCode)
                            : message);
            return new VerificationResult(success, message, frequency, detail);
        } catch (Exception e) {
            return new VerificationResult(false, "验真响应解析失败: " + e.getMessage(), "", "");
        }
    }

    /**
     * 是否验真成功。
     *
     * @param resultCode VerifyResult，成功为 0001
     * @param message    VerifyMessage
     * @return true 表示发票一致/查验成功
     */
    static boolean isVerifySuccess(String resultCode, String message) {
        if ("0001".equals(resultCode)) {
            return true;
        }
        return message != null && message.contains("查验成功");
    }

    /**
     * 优先从根节点取字段，缺省再读 words_result。
     *
     * @param root      响应根节点
     * @param words     words_result 节点
     * @param fieldName 字段名
     * @return 非空文本，否则空串
     */
    static String firstText(JsonNode root, JsonNode words, String fieldName) {
        String fromRoot = root != null ? root.path(fieldName).asText("") : "";
        if (!fromRoot.isBlank()) {
            return fromRoot;
        }
        return words != null ? words.path(fieldName).asText("") : "";
    }

    private static String firstNonBlank(String a, String b) {
        return (a != null && !a.isBlank()) ? a : (b == null ? "" : b);
    }

    private static String buildVerifyDetail(String message, String frequency, String invalidSign) {
        StringBuilder sb = new StringBuilder(
                (message != null && !message.isBlank()) ? message : "查验成功，发票一致");
        if (!frequency.isBlank()) {
            sb.append("（历史查验 ").append(frequency).append(" 次）");
        }
        if ("Y".equals(invalidSign)) {
            sb.append("\n⚠️ 该发票已作废");
        } else if ("H".equals(invalidSign) || "BH".equals(invalidSign) || "QH".equals(invalidSign)) {
            sb.append("\n⚠️ 该发票已冲红");
        }
        return sb.toString();
    }

    /**
     * 百度 OCR 返回的发票类型中文名 → 验真 API 英文代码。
     */
    static String mapInvoiceType(String ocrType) {
        if (ocrType == null || ocrType.isBlank()) return "elec_normal_invoice";
        // 数电票/全电票优先匹配（号码20位，与普票/专票不同）
        if (ocrType.contains("全电") || ocrType.contains("数电")) {
            return ocrType.contains("专用") ? "elec_invoice_special" : "elec_invoice_normal";
        }
        // 电子发票（普通发票）这种格式也是数电票，关键字"电子发票"且不含"增值税"
        if (ocrType.startsWith("电子发票") || ocrType.contains("电子发票")) {
            return ocrType.contains("专用") ? "elec_invoice_special" : "elec_invoice_normal";
        }
        if (ocrType.contains("专用")) {
            return ocrType.contains("电子") ? "elec_special_vat_invoice" : "special_vat_invoice";
        }
        if (ocrType.contains("普通")) {
            if (ocrType.contains("电子")) return "elec_normal_invoice";
            if (ocrType.contains("卷")) return "roll_normal_invoice";
            if (ocrType.contains("通行费")) return "toll_elec_normal_invoice";
            return "normal_invoice";
        }
        if (ocrType.contains("区块链")) return "blockchain_invoice";
        if (ocrType.contains("机动车")) return "motor_vehicle_invoice";
        if (ocrType.contains("二手")) return "used_vehicle_invoice";
        if (ocrType.contains("货运")) return "special_freight_transport_invoice";
        return "elec_normal_invoice";
    }

    /** 百度 OCR 返回的日期格式 (yyyy年MM月dd日) → 验真格式 (yyyyMMdd) */
    static String toVerifyDateFormat(String ocrDate) {
        if (ocrDate == null || ocrDate.isBlank()) return "";
        return ocrDate.replaceAll("[^0-9]", "");
    }

    static String extractLast6(String s) {
        if (s == null || s.isBlank()) return "";
        return s.length() <= 6 ? s : s.substring(s.length() - 6);
    }

    private static String field(Map<String, String> fields, String key) {
        return fields.getOrDefault(key, "");
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
