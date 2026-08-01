package com.example.demo.service.invoice;

import com.example.demo.service.excel.ExcelMcpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link InvoiceService} 台账写入路径与错误处理单测。
 */
class InvoiceServiceTest {

    @TempDir
    Path tempDir;

    private BaiduOcrService ocrService;
    private ExcelMcpClient excelMcpClient;
    private InvoiceService service;
    private Path ledgerPath;

    @BeforeEach
    void setUp() {
        ocrService = mock(BaiduOcrService.class);
        excelMcpClient = mock(ExcelMcpClient.class);
        ledgerPath = tempDir.resolve("发票台账.xlsx");
        when(excelMcpClient.isEnabled()).thenReturn(true);
        when(excelMcpClient.resolvePath("发票台账.xlsx")).thenReturn(ledgerPath);
        when(excelMcpClient.toMcpFilePath("发票台账.xlsx")).thenReturn(ledgerPath.toString());
        service = new InvoiceService(ocrService, excelMcpClient);
    }

    @Test
    void verify_trueInvoice_writesListOfListsWithAbsolutePath() throws Exception {
        InvoiceRecord record = sampleRecord();
        when(ocrService.recognize(any())).thenReturn(record);
        when(ocrService.verifyAgainstTaxBureau(record))
                .thenReturn(new VerificationResult(true, "查验成功发票一致", "1", "查验成功发票一致"));

        when(excelMcpClient.callTool(eq("create_workbook"), anyString())).thenAnswer(inv -> {
            Files.writeString(ledgerPath, "xlsx-placeholder");
            return "ok";
        });
        when(excelMcpClient.callTool(eq("write_data_to_excel"), anyString())).thenReturn("ok");
        // excel_mcp 实际 metadata：sheets 为字符串列表 + used_ranges
        when(excelMcpClient.callTool(eq("get_workbook_metadata"), anyString()))
                .thenReturn("{'filename': '发票台账.xlsx', 'sheets': ['Sheet1'], 'used_ranges': {'Sheet1': 'A1:A1'}}")
                .thenReturn("{'filename': '发票台账.xlsx', 'sheets': ['Sheet1'], 'used_ranges': {'Sheet1': 'A1:J1'}}")
                .thenReturn("{'filename': '发票台账.xlsx', 'sheets': ['Sheet1'], 'used_ranges': {'Sheet1': 'A1:J2'}}");

        String result = service.verify(new byte[]{1, 2, 3});

        assertTrue(result.contains("已保存到发票台账"));
        assertTrue(result.contains(ledgerPath.toString()));
        verify(excelMcpClient, atLeastOnce()).callTool(eq("write_data_to_excel"), argThat(json ->
                json.contains("发票台账.xlsx")
                        && json.contains("Sheet1")
                        && json.contains("26517000000297058765")
                        && json.contains("[[")
                        && !json.contains("\"发票号码\":")));
    }

    @Test
    void verify_trueInvoice_mcpError_doesNotClaimSaved() {
        InvoiceRecord record = sampleRecord();
        when(ocrService.recognize(any())).thenReturn(record);
        when(ocrService.verifyAgainstTaxBureau(record))
                .thenReturn(new VerificationResult(true, "查验成功发票一致", "1", "ok"));
        when(excelMcpClient.callTool(anyString(), anyString()))
                .thenReturn("There was an error executing the tool. The tool returned: validation error");

        String result = service.verify(new byte[]{1});

        assertTrue(result.contains("写入 Excel 台账失败"));
        assertFalse(result.contains("已保存到发票台账"));
    }

    @Test
    void isMcpError_detectsValidationError() {
        assertTrue(InvoiceService.isMcpError(
                "There was an error executing the tool. The tool returned: 1 validation error"));
        assertFalse(InvoiceService.isMcpError("Data written successfully"));
    }

    @Test
    void parseUsedRange_fromExcelMcpPythonDict() {
        String meta = "{'filename': '发票台账.xlsx', 'sheets': ['Sheet1'], "
                + "'used_ranges': {'Sheet1': 'A1:J2'}}";
        assertEquals(2, InvoiceService.parseUsedRangeEndRow(meta));
        assertEquals("Sheet1", InvoiceService.firstSheetName(meta));
        assertTrue(InvoiceService.hasWritableUsedRange(meta, 2));
        assertFalse(InvoiceService.hasWritableUsedRange(
                "{'used_ranges': {'Sheet1': 'A1:A1'}}", 2));
    }

    private static InvoiceRecord sampleRecord() {
        return new InvoiceRecord(
                "", "26517000000297058765", "2026年02月28日", "160.51", "",
                "销售方A", "", "购买方B", "", "电子发票（普通发票）", Map.of());
    }
}
