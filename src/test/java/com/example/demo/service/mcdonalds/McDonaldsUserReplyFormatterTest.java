package com.example.demo.service.mcdonalds;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsUserReplyFormatterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void formatAccount_fromJsonData() throws Exception {
        String raw = """
                {"data":{"availablePoint":"7592","accumulativePoint":"141760","frozenPoint":"30",
                "currentMouthExpirePoint":"0","nextMouthExpirePoint":"100"}}
                """;
        String formatted = McDonaldsUserReplyFormatter.formatAccount("", raw, objectMapper);
        assertTrue(formatted.contains("可用积分：7592"));
        assertTrue(formatted.contains("累计积分：141760"));
        assertFalse(formatted.contains("availablePoint"));
        assertFalse(formatted.contains("API Response"));
    }

    @Test
    void formatBindCoupons_stripsIds() {
        String raw = """
                ### 🎉 领券结果
                **总计**: 2 张优惠券
                **成功**: 2 张
                #### ✅ 成功领取的优惠券：
                - **9.9元薯你最甜**
                  - couponId：ABC123
                  - couponCode：MCD123
                  - 图片：[图片]
                - **14元麦乐鸡买一送一**
                  - couponId：DEF456
                  - couponCode：MCD456
                """;
        String formatted = McDonaldsUserReplyFormatter.formatBindCoupons(raw);
        assertTrue(formatted.contains("9.9元薯你最甜"));
        assertTrue(formatted.contains("总计"));
        assertFalse(formatted.contains("couponId"));
        assertFalse(formatted.contains("couponCode"));
        assertFalse(formatted.contains("MCD123"));
    }

    @Test
    void stripTechnicalNoise_removesApiResponseBlock() {
        String raw = """
                API Response Information
                Below is the response from an API call.
                Response Structure
                Content-Type: application/json
                - `code` (Type: integer)
                Original Response
                {"code":200}
                """;
        String cleaned = McDonaldsUserReplyFormatter.stripTechnicalNoise(raw);
        assertFalse(cleaned.contains("API Response"));
        assertFalse(cleaned.contains("Content-Type"));
    }
}
