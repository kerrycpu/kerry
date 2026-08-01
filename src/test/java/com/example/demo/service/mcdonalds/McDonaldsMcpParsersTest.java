package com.example.demo.service.mcdonalds;

import com.example.demo.agent.skill.mcdonalds.McDonaldsCartState;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsMcpParsersTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsePriceSummary_formatsYuan() throws Exception {
        String raw = """
                {"data":{"price":2200,"productPrice":1600,"deliveryPrice":600,
                "productList":[{"productName":"测试套餐","quantity":1,"subtotal":1600}],
                "takeWayList":[{"code":"locker-in"}]}}
                """;
        McDonaldsMcpParsers.PriceSummary summary = McDonaldsMcpParsers.parsePriceSummary(raw, objectMapper);
        assertTrue(summary.text().contains("测试套餐"));
        assertTrue(summary.text().contains("22.00"));
        assertEquals("locker-in", summary.takeWayCode());
    }

    @Test
    void parseAddresses_fromTextWrapper() {
        String inner = "{\"success\":true,\"data\":{\"addresses\":[{\"addressId\":\"103\","
                + "\"fullAddress\":\"杭州西湖区测试路1号\",\"contactName\":\"张三\"}]}}";
        String raw = "{\"_text\":" + objectMapper.valueToTree(inner).toString() + "}";
        List<McDonaldsCartState.AddressOption> list =
                McDonaldsMcpParsers.parseAddresses(raw, inner, objectMapper);
        assertEquals(1, list.size());
        assertEquals("103", list.get(0).addressId());
        assertTrue(list.get(0).fullAddress().contains("杭州"));
    }

    @Test
    void parseAddresses_fromMarkdown() {
        String markdown = """
                ### 配送地址列表
                **1.** 张三 152****6666
                - 地址：浙江省杭州市西湖区测试路1号
                - 地址ID：103
                """;
        List<McDonaldsCartState.AddressOption> list =
                McDonaldsMcpParsers.parseAddresses("{\"_text\":\"ignored\"}", markdown, objectMapper);
        assertEquals(1, list.size());
        assertEquals("103", list.get(0).addressId());
        assertTrue(list.get(0).fullAddress().contains("杭州"));
    }

    @Test
    void parseAddresses_fromStructuredComposite() {
        String raw = """
                {"_text":"### 配送地址","_structured":{"success":true,"data":{"addresses":
                [{"addressId":"88","fullAddress":"北京朝阳区测试小区"}]}}}
                """;
        List<McDonaldsCartState.AddressOption> list =
                McDonaldsMcpParsers.parseAddresses(raw, "", objectMapper);
        assertEquals(1, list.size());
        assertEquals("88", list.get(0).addressId());
    }
}
