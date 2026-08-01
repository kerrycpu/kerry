package com.example.demo.service.mcdonalds;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsMenuFormatterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void format_buildsReadableSummary() throws Exception {
        String rawJson = """
                {"data":{"categories":[{"name":"人气热卖","meals":[{"code":"920215"}]}],
                "meals":{"920215":{"name":"培根安格斯厚牛堡大套餐","currentPrice":"55.5"}}}}
                """;
        String formatted = McDonaldsMenuFormatter.format("", rawJson, objectMapper);
        assertTrue(formatted.contains("人气热卖"));
        assertTrue(formatted.contains("培根安格斯厚牛堡大套餐"));
        assertTrue(formatted.contains("55.5"));
    }
}
