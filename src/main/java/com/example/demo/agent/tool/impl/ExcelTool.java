package com.example.demo.agent.tool.impl;

import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.excel.ExcelMcpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Excel 文件操作 Tool。
 *
 * <p>通过 action 路由到 Excel MCP Server。
 * {@code write_data} 会将 List[Dict] 规范为 MCP 要求的二维数组 List[List]，
 * 并将误传的 {@code Sheet} 纠正为默认表 {@code Sheet1}。</p>
 */
@Slf4j
@Component
public class ExcelTool implements Tool {

    private final ExcelMcpClient mcpClient;
    private final ObjectMapper objectMapper;

    /**
     * @param mcpClient    Excel MCP 客户端
     * @param objectMapper JSON 解析
     */
    public ExcelTool(ExcelMcpClient mcpClient, ObjectMapper objectMapper) {
        this.mcpClient = mcpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "excel";
    }

    @Override
    public String description() {
        return "操作 Excel 文件：创建、读取、写入数据、生成图表、创建透视表、应用公式。"
                + "所有文件操作限定在 data/excel/ 目录下。"
                + "write_data 的 data 推荐二维数组如 [[\"列1\",\"列2\"],[\"a\",\"b\"]]；"
                + "也可传对象数组，工具会自动转成二维表。"
                + "工作表默认 Sheet1，不要传 Sheet。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", Map.of(
                "type", "string",
                "enum", List.of(
                        "create_workbook", "get_metadata",
                        "create_sheet", "list_sheets",
                        "read_data", "write_data",
                        "create_chart", "create_pivot",
                        "apply_formula", "format_range"
                ),
                "description", "操作类型"));
        props.put("filepath", Map.of(
                "type", "string",
                "description", "Excel 文件路径（相对 data/excel/，如 report.xlsx）"));
        props.put("sheet_name", Map.of(
                "type", "string",
                "description", "工作表名称，默认 Sheet1（勿用 Sheet，否则会多出一张空表）"));
        props.put("data", Map.of(
                "type", "string",
                "description", "写入数据 JSON：优先 [[\"列\",\"值\"],[\"a\",\"b\"]]；"
                        + "也可 [{\"列\":\"a\"}] 由工具自动转换"));
        props.put("chart_type", Map.of(
                "type", "string",
                "enum", List.of("line", "bar", "pie", "scatter", "area"),
                "description", "图表类型"));
        props.put("data_range", Map.of(
                "type", "string",
                "description", "数据范围，如 A1:D10"));
        props.put("target_cell", Map.of(
                "type", "string",
                "description", "目标单元格位置，如 E5"));
        props.put("title", Map.of(
                "type", "string",
                "description", "图表标题"));
        props.put("formula", Map.of(
                "type", "string",
                "description", "Excel 公式，如 =SUM(A1:A10)"));
        props.put("cell", Map.of(
                "type", "string",
                "description", "公式所在单元格，如 B6"));
        props.put("rows", Map.of(
                "type", "string",
                "description", "透视表行字段，JSON 数组，如 [\"地区\"]"));
        props.put("values", Map.of(
                "type", "string",
                "description", "透视表值字段，JSON 数组，如 [\"销售额\"]"));
        props.put("agg_func", Map.of(
                "type", "string",
                "enum", List.of("sum", "count", "average", "max", "min"),
                "description", "透视表聚合函数，默认 average"));
        return Map.of("type", "object", "properties", props,
                "required", List.of("action", "filepath"));
    }

    @Override
    public boolean supports(String userId, String userMessage) {
        return mcpClient.isEnabled();
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    @Override
    public String execute(String userId, String input) {
        String action = ToolJson.field(input, "action");
        if (action == null || action.isBlank()) {
            return "错误：缺少 action 参数";
        }

        try {
            String filepath = resolvePath(input);

            return switch (action) {
                case "create_workbook" -> {
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    yield checkResult(mcpClient.callTool("create_workbook", args.toString()));
                }
                case "get_metadata" -> {
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("include_ranges", true);
                    yield checkResult(mcpClient.callTool("get_workbook_metadata", args.toString()));
                }
                case "create_sheet" -> {
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    yield checkResult(mcpClient.callTool("create_worksheet", args.toString()));
                }
                case "list_sheets" -> {
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("include_ranges", true);
                    String meta = checkResult(mcpClient.callTool("get_workbook_metadata", args.toString()));
                    yield "📋 工作表列表：\n" + extractSheets(meta);
                }
                case "read_data" -> {
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    args.put("preview_only", true);
                    yield checkResult(mcpClient.callTool("read_data_from_excel", args.toString()));
                }
                case "write_data" -> writeData(filepath, input);
                case "create_chart" -> {
                    String range = ToolJson.field(input, "data_range", "");
                    String chartType = ToolJson.field(input, "chart_type", "bar");
                    String target = ToolJson.field(input, "target_cell", "");
                    if (range.isBlank() || target.isBlank()) {
                        yield "错误：create_chart 需要 data_range 和 target_cell";
                    }
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    args.put("data_range", range);
                    args.put("chart_type", chartType);
                    args.put("target_cell", target);
                    args.put("title", ToolJson.field(input, "title", ""));
                    yield checkResult(mcpClient.callTool("create_chart", args.toString()));
                }
                case "create_pivot" -> {
                    String range = ToolJson.field(input, "data_range", "");
                    String target = ToolJson.field(input, "target_cell", "");
                    if (range.isBlank() || target.isBlank()) {
                        yield "错误：create_pivot 需要 data_range 和 target_cell";
                    }
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    args.put("data_range", range);
                    args.put("target_cell", target);
                    args.put("agg_func", ToolJson.field(input, "agg_func", "sum"));
                    String rowsStr = ToolJson.field(input, "rows", "");
                    String valuesStr = ToolJson.field(input, "values", "");
                    if (!rowsStr.isBlank()) {
                        args.set("rows", objectMapper.readTree(rowsStr));
                    }
                    if (!valuesStr.isBlank()) {
                        args.set("values", objectMapper.readTree(valuesStr));
                    }
                    yield checkResult(mcpClient.callTool("create_pivot_table", args.toString()));
                }
                case "apply_formula" -> {
                    String cell = ToolJson.field(input, "cell", "");
                    String formula = ToolJson.field(input, "formula", "");
                    if (cell.isBlank() || formula.isBlank()) {
                        yield "错误：apply_formula 需要 cell 和 formula";
                    }
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    args.put("cell", cell);
                    args.put("formula", formula);
                    yield checkResult(mcpClient.callTool("apply_formula", args.toString()));
                }
                case "format_range" -> {
                    String range = ToolJson.field(input, "data_range", "");
                    if (range.isBlank()) {
                        yield "错误：format_range 需要 data_range";
                    }
                    ObjectNode args = objectMapper.createObjectNode();
                    args.put("filepath", filepath);
                    args.put("sheet_name", resolveSheetName(input));
                    args.put("range", range);
                    yield checkResult(mcpClient.callTool("format_range", args.toString()));
                }
                default -> "错误：不支持的操作 " + action;
            };
        } catch (SecurityException e) {
            return "错误：文件路径不安全 — " + e.getMessage();
        } catch (Exception e) {
            log.error("Excel 工具异常: {}", e.getMessage());
            return "错误：Excel 操作失败 — " + e.getMessage();
        }
    }

    /**
     * 写入数据：规范为 List[List] 后调用 MCP。
     *
     * @param filepath MCP 绝对路径
     * @param input    Tool JSON
     * @return 成功摘要或错误
     */
    private String writeData(String filepath, String input) throws Exception {
        String dataStr = ToolJson.field(input, "data", "");
        if (dataStr.isBlank()) {
            return "错误：write_data 需要 data 参数";
        }
        ArrayNode rows = normalizeWriteData(dataStr);
        String sheetName = resolveSheetName(input);
        ObjectNode args = objectMapper.createObjectNode();
        args.put("filepath", filepath);
        args.put("sheet_name", sheetName);
        args.put("start_cell", ToolJson.field(input, "start_cell", "A1"));
        args.set("data", rows);

        String result = mcpClient.callTool("write_data_to_excel", args.toString());
        if (isMcpError(result)) {
            log.warn("excel write_data 失败: sheet={} err={}", sheetName, result);
            return "错误：写入 Excel 失败 — " + result;
        }
        log.info("excel write_data 成功: sheet={} rows={}", sheetName, rows.size());
        return "✅ 已写入 " + filepath + " / " + sheetName + "（" + rows.size() + " 行）\n" + result;
    }

    /**
     * 将 LLM 传入的 data 规范为 MCP 所需的二维数组。
     *
     * <p>支持：已是 List[List]；List[Dict]（首行取 key 作表头）；
     * 以及 data 被二次 JSON 字符串化的情况。</p>
     *
     * @param dataStr data 字段原文
     * @return 二维数组节点
     */
    ArrayNode normalizeWriteData(String dataStr) throws Exception {
        JsonNode node = objectMapper.readTree(dataStr);
        if (node.isTextual()) {
            node = objectMapper.readTree(node.asText());
        }
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException("data 必须是非空 JSON 数组");
        }
        JsonNode first = node.get(0);
        if (first.isArray()) {
            return (ArrayNode) node;
        }
        if (!first.isObject()) {
            throw new IllegalArgumentException("data 每行须为数组或对象");
        }

        List<String> keys = new ArrayList<>();
        first.properties().forEach(e -> keys.add(e.getKey()));

        ArrayNode rows = objectMapper.createArrayNode();
        ArrayNode header = objectMapper.createArrayNode();
        keys.forEach(header::add);
        rows.add(header);

        for (JsonNode obj : node) {
            ArrayNode row = objectMapper.createArrayNode();
            for (String key : keys) {
                JsonNode v = obj.get(key);
                if (v == null || v.isNull()) {
                    row.add("");
                } else if (v.isNumber() || v.isBoolean()) {
                    row.add(v);
                } else {
                    row.add(v.asText(""));
                }
            }
            rows.add(row);
        }
        return rows;
    }

    /**
     * 解析工作表名：空或 {@code Sheet} 一律落到 {@code Sheet1}。
     *
     * @param input Tool JSON
     * @return 工作表名
     */
    static String resolveSheetName(String input) {
        String name = ToolJson.field(input, "sheet_name", "Sheet1");
        if (name == null || name.isBlank() || "Sheet".equalsIgnoreCase(name.strip())) {
            return "Sheet1";
        }
        return name.strip();
    }

    /**
     * MCP 错误则包装为「错误：」前缀，便于上层识别。
     *
     * @param result callTool 返回
     * @return 原结果或错误串
     */
    static String checkResult(String result) {
        if (isMcpError(result)) {
            return "错误：Excel MCP — " + result;
        }
        return result == null ? "" : result;
    }

    static boolean isMcpError(String result) {
        if (result == null || result.isBlank()) {
            return true;
        }
        String lower = result.strip().toLowerCase();
        return lower.startsWith("错误")
                || lower.startsWith("error")
                || lower.contains("there was an error")
                || lower.contains("validation error")
                || lower.contains("filenotfounderror");
    }

    private String resolvePath(String input) {
        String filepath = ToolJson.field(input, "filepath", "");
        if (filepath.isBlank()) {
            throw new SecurityException("缺少 filepath 参数");
        }
        mcpClient.resolvePath(filepath);
        return mcpClient.toMcpFilePath(filepath);
    }

    private String extractSheets(String metaJson) {
        try {
            String text = metaJson;
            if (text != null && text.contains("'") && !text.contains("\"")) {
                text = text.replace('\'', '"');
            }
            JsonNode node = objectMapper.readTree(text);
            StringBuilder sb = new StringBuilder();
            if (node.has("sheets")) {
                for (JsonNode s : node.get("sheets")) {
                    if (s.isTextual()) {
                        sb.append("• ").append(s.asText()).append("\n");
                    } else if (s.has("name")) {
                        sb.append("• ").append(s.get("name").asText()).append("\n");
                    }
                }
            }
            return sb.isEmpty() ? metaJson : sb.toString();
        } catch (Exception e) {
            return metaJson;
        }
    }
}
