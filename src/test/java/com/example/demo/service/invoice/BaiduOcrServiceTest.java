package com.example.demo.service.invoice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * {@link BaiduOcrService} 验真响应解析单测。
 */
class BaiduOcrServiceTest {

    private BaiduOcrService service;

    @BeforeEach
    void setUp() {
        service = new BaiduOcrService(mock(BaiduOcrTokenProvider.class), "");
    }

    @Test
    void parseVerifyResponse_rootLevelSuccessFields() {
        // 与线上数电票实际响应一致：验真字段在根节点，words_result 无 VerifyResult
        String json = """
                {
                  "InvalidSign": "N",
                  "words_result_num": 45,
                  "VerifyMessage": "查验成功发票一致",
                  "VerifyFrequency": "5",
                  "words_result": {
                    "InvoiceNum": "26517000000297058765",
                    "TotalAmount": "160.51"
                  }
                }
                """;

        VerificationResult result = service.parseVerifyResponse(json);

        assertTrue(result.success());
        assertEquals("查验成功发票一致", result.message());
        assertEquals("5", result.frequency());
        assertTrue(result.detail().contains("查验成功"));
        assertTrue(result.detail().contains("5"));
    }

    @Test
    void parseVerifyResponse_wordsResultWithVerifyResult0001() {
        String json = """
                {
                  "words_result": {
                    "VerifyResult": "0001",
                    "VerifyMessage": "查验成功发票一致",
                    "VerifyFrequency": "2",
                    "InvalidSign": "N"
                  }
                }
                """;

        VerificationResult result = service.parseVerifyResponse(json);

        assertTrue(result.success());
        assertEquals("查验成功发票一致", result.message());
        assertEquals("2", result.frequency());
    }

    @Test
    void parseVerifyResponse_failedMessage() {
        String json = """
                {
                  "VerifyResult": "0009",
                  "VerifyMessage": "发票不存在",
                  "words_result": {}
                }
                """;

        VerificationResult result = service.parseVerifyResponse(json);

        assertFalse(result.success());
        assertEquals("发票不存在", result.message());
        assertTrue(result.detail().contains("发票不存在"));
    }

    @Test
    void parseVerifyResponse_errorCode() {
        String json = """
                {"error_code": 17, "error_msg": "Open api daily request limit reached"}
                """;

        VerificationResult result = service.parseVerifyResponse(json);

        assertFalse(result.success());
        assertTrue(result.message().contains("daily request limit")
                || result.message().contains("17"));
    }
}
