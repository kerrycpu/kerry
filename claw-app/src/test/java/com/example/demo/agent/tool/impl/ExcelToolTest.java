package com.example.demo.agent.tool.impl;

import com.example.demo.service.excel.ExcelMcpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link ExcelTool} 路径与 write_data 规范化单测。
 */
class ExcelToolTest {

    @TempDir
    Path tempDir;

    private ExcelMcpClient mcpClient;
    private ExcelTool tool;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mcpClient = mock(ExcelMcpClient.class);
        when(mcpClient.isEnabled()).thenReturn(true);
        when(mcpClient.resolvePath("report.xlsx")).thenReturn(tempDir.resolve("report.xlsx"));
        when(mcpClient.toMcpFilePath("report.xlsx")).thenReturn(tempDir.resolve("report.xlsx").toString());
        when(mcpClient.resolvePath("发票查验结果_20260801.xlsx"))
                .thenReturn(tempDir.resolve("发票查验结果_20260801.xlsx"));
        when(mcpClient.toMcpFilePath("发票查验结果_20260801.xlsx"))
                .thenReturn(tempDir.resolve("发票查验结果_20260801.xlsx").toString());
        tool = new ExcelTool(mcpClient, mapper);
    }

    @Test
    void createWorkbook_usesAbsoluteMcpPath() {
        when(mcpClient.callTool(eq("create_workbook"), anyString())).thenReturn("created");

        String result = tool.execute("""
                {"action":"create_workbook","filepath":"report.xlsx"}""");

        assertEquals("created", result);
        verify(mcpClient).callTool(eq("create_workbook"), argThat(json ->
                json.contains("report.xlsx") && !json.contains("\"filepath\":\"report.xlsx\"")));
    }

    @Test
    void writeData_convertsDictRowsToListOfLists_andMapsSheetToSheet1() {
        when(mcpClient.callTool(eq("write_data_to_excel"), anyString())).thenReturn("ok");

        String result = tool.execute("""
                {"action":"write_data","filepath":"发票查验结果_20260801.xlsx","sheet_name":"Sheet",
                "data":"[{\\"字段\\":\\"发票类型\\",\\"内容\\":\\"电子发票\\"},{\\"字段\\":\\"发票号码\\",\\"内容\\":\\"123\\"}]"}
                """);

        assertTrue(result.startsWith("✅"));
        verify(mcpClient).callTool(eq("write_data_to_excel"), argThat(json ->
                json.contains("\"sheet_name\":\"Sheet1\"")
                        && json.contains("[[")
                        && json.contains("字段")
                        && json.contains("发票类型")
                        && json.contains("电子发票")
                        && !json.contains("\"字段\":")));
    }

    @Test
    void normalizeWriteData_dictArrayBecomesHeaderPlusRows() throws Exception {
        ArrayNode rows = tool.normalizeWriteData(
                "[{\"字段\":\"发票类型\",\"内容\":\"电子发票\"},{\"字段\":\"发票号码\",\"内容\":\"123\"}]");
        assertEquals(3, rows.size());
        assertEquals("字段", rows.get(0).get(0).asText());
        assertEquals("内容", rows.get(0).get(1).asText());
        assertEquals("发票类型", rows.get(1).get(0).asText());
        assertEquals("123", rows.get(2).get(1).asText());
    }

    @Test
    void resolveSheetName_mapsSheetToSheet1() {
        assertEquals("Sheet1", ExcelTool.resolveSheetName("{\"sheet_name\":\"Sheet\"}"));
        assertEquals("Sheet1", ExcelTool.resolveSheetName("{}"));
        assertEquals("明细", ExcelTool.resolveSheetName("{\"sheet_name\":\"明细\"}"));
    }

    @Test
    void writeData_surfacesMcpValidationError() {
        when(mcpClient.callTool(eq("write_data_to_excel"), anyString()))
                .thenReturn("There was an error executing the tool. validation error for data.0");

        String result = tool.execute("""
                {"action":"write_data","filepath":"report.xlsx",
                "data":"[[\\"a\\",\\"b\\"],[\\"1\\",\\"2\\"]]"}""");

        assertTrue(result.startsWith("错误"));
        assertTrue(result.contains("validation error"));
    }
}
