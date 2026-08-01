package com.example.demo.service.invoice;

import com.example.demo.service.excel.ExcelMcpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 发票验证编排服务。
 *
 * <p>编排 OCR 识别 → 字段提取 → 格式校验 → 验真 → 真票写入 Excel 台账
 * （{@code data/excel/发票台账.xlsx}，经 Excel MCP 使用绝对路径写入）。</p>
 */
@Slf4j
@Service
public class InvoiceService {

    private static final String LEDGER_FILE = "发票台账.xlsx";
    /** excel-mcp / openpyxl 新建工作簿默认表名 */
    private static final String SHEET_NAME = "Sheet1";
    /** 台账列顺序；write_data_to_excel 要求 data 为 List[List]，不是 List[Dict] */
    private static final List<String> LEDGER_HEADERS = List.of(
            "发票代码", "发票号码", "开票日期", "金额", "校验码",
            "销售方", "购买方", "发票类型", "验真结果", "查验时间");

    private final BaiduOcrService ocrService;
    private final ExcelMcpClient excelMcpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * @param ocrService     百度 OCR/验真
     * @param excelMcpClient Excel MCP（可选，未注入则跳过台账写入）
     */
    public InvoiceService(
            BaiduOcrService ocrService,
            @Autowired(required = false) ExcelMcpClient excelMcpClient) {
        this.ocrService = ocrService;
        this.excelMcpClient = excelMcpClient;
    }

    /**
     * 验证发票。
     *
     * @param imageBytes 发票图片原始字节
     * @return 格式化后的验证结果文本
     */
    public String verify(byte[] imageBytes) {
        InvoiceRecord record;
        try {
            record = ocrService.recognize(imageBytes);
        } catch (Exception e) {
            log.warn("发票 OCR 识别失败: {}", e.getMessage());
            return "❌ 发票识别失败\n\n" + e.getMessage()
                    + "\n\n请确认图片清晰且为增值税发票。";
        }

        List<String> warnings = InvoiceFieldValidator.check(record);

        VerificationResult verResult = null;
        try {
            verResult = ocrService.verifyAgainstTaxBureau(record);
            log.info("发票验真结果: success={} message={}", verResult.success(), verResult.message());
        } catch (Exception e) {
            log.warn("发票验真 API 调用失败: {}", e.getMessage());
        }

        boolean savedToExcel = false;
        if (verResult != null && verResult.success()) {
            savedToExcel = trySaveToLedger(record);
        }

        return formatResult(record, warnings, verResult, savedToExcel);
    }

    /**
     * 将验真通过的真票写入 Excel 发票台账。
     *
     * @param record OCR 发票字段
     * @return true 表示文件已落盘成功
     */
    private boolean trySaveToLedger(InvoiceRecord record) {
        if (excelMcpClient == null || !excelMcpClient.isEnabled()) {
            log.info("Excel MCP 未就绪，跳过发票台账写入");
            return false;
        }
        try {
            String filepath = excelMcpClient.toMcpFilePath(LEDGER_FILE);
            ensureLedgerExists(filepath);

            String metaJson = requireOk(excelMcpClient.callTool("get_workbook_metadata",
                    obj().put("filepath", filepath).put("include_ranges", true).toString()),
                    "get_workbook_metadata");
            int rowCount = parseRowCount(metaJson);
            // 固定写 Sheet1：与 create_workbook 默认表一致，避免再造空的 Sheet1 / 有数据的 Sheet
            String sheetName = SHEET_NAME;

            ArrayNode data = objectMapper.createArrayNode().add(ledgerRow(
                    record.invoiceCode(),
                    record.invoiceNum(),
                    record.invoiceDate(),
                    record.totalAmount(),
                    record.checkCode(),
                    record.sellerName(),
                    record.buyerName(),
                    record.invoiceType(),
                    "真",
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))));
            ObjectNode writeArgs = objectMapper.createObjectNode();
            writeArgs.put("filepath", filepath);
            writeArgs.put("sheet_name", sheetName);
            writeArgs.put("start_cell", "A" + (rowCount + 1));
            writeArgs.set("data", data);

            String writeResult = requireOk(
                    excelMcpClient.callTool("write_data_to_excel", writeArgs.toString()),
                    "write_data_to_excel");
            log.info("台账写入返回: sheet={} start=A{} result={}",
                    sheetName, rowCount + 1, truncate(writeResult, 200));

            if (!Files.exists(excelMcpClient.resolvePath(LEDGER_FILE))) {
                log.warn("Excel MCP 返回成功但文件不存在: {}", filepath);
                return false;
            }
            // 二次校验：空工作簿 dimension 多为 A1:A1 且无数据
            String metaAfter = excelMcpClient.callTool("get_workbook_metadata",
                    obj().put("filepath", filepath).put("include_ranges", true).toString());
            if (!hasWritableUsedRange(metaAfter, rowCount + 1)) {
                log.warn("写入后 used_range 未增长，疑似未真正落盘: {}", truncate(metaAfter, 300));
                return false;
            }
            log.info("发票已写入台账: num={} row={} path={}",
                    record.invoiceNum(), rowCount + 1, filepath);
            return true;
        } catch (Exception e) {
            log.warn("写入发票台账失败: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 台账不存在时创建工作簿并写表头。
     *
     * @param filepath MCP 绝对路径
     */
    private void ensureLedgerExists(String filepath) {
        if (Files.exists(excelMcpClient.resolvePath(LEDGER_FILE))) {
            String meta = excelMcpClient.callTool("get_workbook_metadata",
                    obj().put("filepath", filepath).toString());
            if (!isMcpError(meta)) {
                return;
            }
            log.warn("台账文件存在但 metadata 失败，尝试重建: {}", meta);
        }

        requireOk(excelMcpClient.callTool("create_workbook",
                obj().put("filepath", filepath).toString()), "create_workbook");

        requireOk(excelMcpClient.callTool("get_workbook_metadata",
                obj().put("filepath", filepath).toString()), "get_workbook_metadata");

        ArrayNode header = objectMapper.createArrayNode()
                .add(ledgerRow(LEDGER_HEADERS.toArray(String[]::new)));
        ObjectNode headerArgs = objectMapper.createObjectNode();
        headerArgs.put("filepath", filepath);
        headerArgs.put("sheet_name", SHEET_NAME);
        headerArgs.put("start_cell", "A1");
        headerArgs.set("data", header);
        requireOk(excelMcpClient.callTool("write_data_to_excel", headerArgs.toString()),
                "write_data_to_excel(header)");
        log.info("发票台账已创建: {} sheet={}", filepath, SHEET_NAME);
    }

    /**
     * 构造一行二维数组数据（excel_mcp write_data_to_excel 要求 List[List]）。
     *
     * @param cells 单元格值
     * @return 一行数组节点
     */
    private ArrayNode ledgerRow(String... cells) {
        ArrayNode row = objectMapper.createArrayNode();
        for (String cell : cells) {
            row.add(cell == null ? "" : cell);
        }
        return row;
    }

    /**
     * 从 metadata 取第一个工作表名，缺省 {@link #SHEET_NAME}。
     *
     * @param metaJson get_workbook_metadata 返回
     * @return 工作表名
     */
    static String firstSheetName(String metaJson) {
        String text = normalizeMeta(unwrapMcpText(metaJson));
        try {
            var node = new ObjectMapper().readTree(text);
            if (node.isTextual()) {
                text = normalizeMeta(node.asText());
                node = new ObjectMapper().readTree(text);
            }
            if (node.has("sheets") && node.get("sheets").isArray() && !node.get("sheets").isEmpty()) {
                var sheet = node.get("sheets").get(0);
                if (sheet.isTextual() && !sheet.asText().isBlank()) {
                    return sheet.asText();
                }
                if (sheet.has("name") && !sheet.get("name").asText("").isBlank()) {
                    return sheet.get("name").asText();
                }
                if (sheet.has("sheet_name") && !sheet.get("sheet_name").asText("").isBlank()) {
                    return sheet.get("sheet_name").asText();
                }
            }
            if (node.has("sheet_names") && node.get("sheet_names").isArray()
                    && !node.get("sheet_names").isEmpty()) {
                return node.get("sheet_names").get(0).asText(SHEET_NAME);
            }
        } catch (Exception ignored) {
            // 继续用正则从文本提取
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)\\b(Sheet\\d+)\\b")
                .matcher(text == null ? "" : text);
        if (m.find()) {
            return m.group(1);
        }
        return SHEET_NAME;
    }

    /**
     * MCP 调用结果校验：错误串则抛异常。
     *
     * @param result   callTool 返回
     * @param toolName 工具名（日志用）
     * @return 原结果
     */
    private static String requireOk(String result, String toolName) {
        if (isMcpError(result)) {
            throw new IllegalStateException(toolName + " 失败: " + result);
        }
        return result == null ? "" : result;
    }

    /**
     * 是否为 Excel MCP 错误返回。
     *
     * @param result callTool 返回
     * @return true 表示失败
     */
    static boolean isMcpError(String result) {
        if (result == null || result.isBlank()) {
            return true;
        }
        String t = result.strip();
        String lower = t.toLowerCase();
        return t.startsWith("错误") || t.startsWith("Error")
                || lower.contains("there was an error")
                || lower.contains("validation error")
                || lower.contains("filenotfounderror")
                || lower.contains("no such file")
                || lower.contains("does not exist")
                || lower.contains("worksheet") && lower.contains("not found")
                || lower.contains("sheet") && lower.contains("not found");
    }

    /**
     * 写入后检查 used_range 是否至少覆盖到目标行。
     *
     * @param metaJson  metadata JSON/文本（含 excel_mcp 的 used_ranges 字典形态）
     * @param minRow    期望至少写到的行号
     * @return true 表示看起来已有数据
     */
    static boolean hasWritableUsedRange(String metaJson, int minRow) {
        if (isMcpError(metaJson)) {
            return false;
        }
        return parseUsedRangeEndRow(metaJson) >= minRow;
    }

    /**
     * 从 metadata 解析已用区域末行号。
     *
     * @param metaJson metadata 原文
     * @return 末行号；解析失败返回 0
     */
    static int parseUsedRangeEndRow(String metaJson) {
        String text = normalizeMeta(unwrapMcpText(metaJson));
        try {
            var node = new ObjectMapper().readTree(text);
            if (node.has("used_ranges") && node.get("used_ranges").isObject()) {
                int max = 0;
                for (var it = node.get("used_ranges").properties().iterator(); it.hasNext(); ) {
                    String range = it.next().getValue().asText("");
                    max = Math.max(max, endRowOfRange(range));
                }
                if (max > 0) {
                    return max;
                }
            }
            if (node.has("sheets") && node.get("sheets").isArray()) {
                for (var sheet : node.get("sheets")) {
                    if (sheet.has("row_count")) {
                        return Math.max(sheet.get("row_count").asInt(), 0);
                    }
                    if (sheet.has("used_range")) {
                        return endRowOfRange(sheet.get("used_range").asText(""));
                    }
                }
            }
        } catch (Exception ignored) {
            // 正则兜底
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)A1:([A-Z]+)(\\d+)")
                .matcher(text == null ? "" : text);
        int max = 0;
        while (m.find()) {
            max = Math.max(max, Integer.parseInt(m.group(2)));
        }
        return max;
    }

    private static int endRowOfRange(String range) {
        if (range == null || range.isBlank()) {
            return 0;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)$").matcher(range);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /**
     * 将 excel_mcp 偶发的 Python dict 单引号文本尽量转为可解析 JSON。
     *
     * @param raw 原始 metadata
     * @return 规范化文本
     */
    static String normalizeMeta(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String t = raw.strip();
        if (t.startsWith("{") && t.contains("'") && !t.contains("\"")) {
            return t.replace('\'', '"');
        }
        return t;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    /**
     * 若 MCP 返回被包在 content[].text 里，取出内层 JSON/文本。
     *
     * @param raw callTool 原始返回
     * @return 可解析的正文
     */
    static String unwrapMcpText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        try {
            var node = new ObjectMapper().readTree(raw);
            if (node.has("content") && node.get("content").isArray()
                    && !node.get("content").isEmpty()) {
                var first = node.get("content").get(0);
                if (first.has("text")) {
                    return first.get("text").asText(raw);
                }
            }
            if (node.isTextual()) {
                return node.asText();
            }
        } catch (Exception ignored) {
            // 已是纯文本/纯 JSON 对象
        }
        return raw;
    }

    private int parseRowCount(String metaJson) {
        int end = parseUsedRangeEndRow(metaJson);
        return end > 0 ? end : 1;
    }

    private String formatResult(InvoiceRecord record, List<String> warnings,
                                  VerificationResult verResult, boolean savedToExcel) {
        StringBuilder sb = new StringBuilder();

        if (verResult != null && verResult.success()) {
            sb.append("✅ 发票验真通过 — 该发票为真\n\n");
            if (savedToExcel) {
                sb.append("📊 已保存到发票台账\n");
                if (excelMcpClient != null) {
                    sb.append("📁 ").append(excelMcpClient.toMcpFilePath(LEDGER_FILE)).append("\n\n");
                } else {
                    sb.append("\n");
                }
            } else {
                sb.append("⚠️ 验真通过，但写入 Excel 台账失败（请检查 Excel MCP / data/excel 目录）\n\n");
            }
        } else if (verResult != null) {
            sb.append("⚠️ 发票验真未通过 → 未写入台账\n").append(verResult.message()).append("\n\n");
        } else {
            sb.append("✅ 发票识别结果（验真服务暂不可用）\n\n");
        }

        appendField(sb, "发票代码", record.invoiceCode());
        appendField(sb, "发票号码", record.invoiceNum());
        appendField(sb, "开票日期", formatDate(record.invoiceDate()));
        appendField(sb, "金额（不含税）", formatAmount(record.totalAmount()));
        if (!record.checkCode().isBlank()) {
            appendField(sb, "校验码", record.checkCode());
        }
        if (!record.sellerName().isBlank()) {
            sb.append("\n【销售方】\n");
            appendField(sb, "名称", record.sellerName());
            if (!record.sellerTaxNo().isBlank()) {
                appendField(sb, "纳税人识别号", record.sellerTaxNo());
            }
        }
        if (!record.buyerName().isBlank()) {
            sb.append("\n【购买方】\n");
            appendField(sb, "名称", record.buyerName());
            if (!record.buyerTaxNo().isBlank()) {
                appendField(sb, "纳税人识别号", record.buyerTaxNo());
            }
        }
        if (!record.invoiceType().isBlank()) {
            sb.append("\n发票类型: ").append(record.invoiceType()).append("\n");
        }

        sb.append("\n📋 格式校验: ");
        if (warnings.isEmpty()) {
            sb.append("通过 ✅");
        } else {
            sb.append("发现 ").append(warnings.size()).append(" 个问题 ⚠️\n");
            for (String w : warnings) {
                sb.append("  • ").append(w).append("\n");
            }
        }

        if (verResult != null) {
            sb.append("\n【验真详情】\n");
            sb.append("  ").append(verResult.detail()).append("\n");
            if (!verResult.frequency().isBlank()) {
                sb.append("  查验次数: ").append(verResult.frequency()).append(" 次\n");
            }
        } else {
            sb.append("\n⚠️ 验真服务未连接，仅做了格式校验。\n");
            sb.append("请访问 https://inv-veri.chinatax.gov.cn 自行核实。\n");
        }

        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String label, String value) {
        sb.append("  ").append(label).append(": ").append(value).append("\n");
    }

    private static String formatDate(String raw) {
        if (raw.isBlank()) return "未知";
        return raw;
    }

    private static String formatAmount(String raw) {
        if (raw.isBlank()) return "未知";
        try {
            double d = Double.parseDouble(raw);
            return String.format("¥%,.2f", d);
        } catch (NumberFormatException e) {
            return raw + " 元";
        }
    }

    private ObjectNode obj() { return objectMapper.createObjectNode(); }
}
