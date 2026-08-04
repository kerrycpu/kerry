package com.example.demo.service.mcdonalds;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsMenuFormatterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void format_buildsReadableSummary() {
        String rawJson = """
                {"data":{"categories":[{"name":"人气热卖","meals":[{"code":"920215"}]}],
                "meals":{"920215":{"name":"培根安格斯厚牛堡大套餐","currentPrice":"55.5"}}}}
                """;
        String formatted = McDonaldsMenuFormatter.format("", rawJson, objectMapper);
        assertTrue(formatted.contains("人气热卖"));
        assertTrue(formatted.contains("培根安格斯厚牛堡大套餐"));
        assertTrue(formatted.contains("55.5"));
        assertFalse(formatted.contains("\"categories\""));
        assertFalse(formatted.contains("920215"));
    }

    @Test
    void format_rootCategoriesJson_neverDumpsRaw() {
        String raw = """
                {"categories":[{"name":"蘸酱炸鸡","meals":[{"code":"1","tags":["上新"]},
                {"code":"2","name":"麦辣鸡翅","tags":[]}]}],
                "meals":{"1":{"name":"炸鸡桶","currentPrice":"39"},
                "2":{"name":"麦辣鸡翅","currentPrice":"15"}}}
                """;
        String formatted = McDonaldsMenuFormatter.format(raw, raw, objectMapper);
        assertTrue(formatted.contains("蘸酱炸鸡"));
        assertTrue(formatted.contains("炸鸡桶") || formatted.contains("麦辣鸡翅"));
        assertFalse(formatted.trim().startsWith("{"));
        assertFalse(formatted.contains("\"code\""));
    }

    @Test
    void format_textOnlyJson_neverEchoesJson() {
        String text = "{\"categories\":[{\"name\":\"开心乐园\",\"meals\":[]}]}";
        String formatted = McDonaldsMenuFormatter.format(text, null, objectMapper);
        assertFalse(formatted.contains("\"categories\""));
        assertTrue(formatted.contains("餐品") || formatted.contains("菜单"));
    }

    @Test
    void queryMeals_toolUsesMenuFormatter() {
        String raw = """
                {"data":{"categories":[{"name":"饮品","meals":[{"code":"c1"}]}],
                "meals":{"c1":{"name":"可乐","currentPrice":"10"}}}}
                """;
        String formatted = McDonaldsUserReplyFormatter.format(
                "query-meals", raw, raw, objectMapper);
        assertTrue(formatted.contains("可乐"));
        assertFalse(formatted.contains("\"categories\""));
    }
}
