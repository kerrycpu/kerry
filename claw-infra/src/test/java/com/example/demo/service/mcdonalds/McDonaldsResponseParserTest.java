package com.example.demo.service.mcdonalds;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsResponseParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void firstStore_fromDataArray() throws Exception {
        String json = """
                {"data":[{"storeCode":"SC001","beCode":"BE01","storeName":"测试餐厅"}]}
                """;
        McDonaldsStoreRef ref = McDonaldsResponseParser.firstStore(json, objectMapper).orElseThrow();
        assertEquals("SC001", ref.storeCode());
        assertEquals("BE01", ref.beCode());
    }
}
