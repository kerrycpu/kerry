package com.example.demo.agent.skill.mcdonalds;

import com.example.demo.service.mcdonalds.McDonaldsMealOption;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class McDonaldsMealCatalogTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void loadAll_fromStructuredComposite() throws Exception {
        String raw = """
                {"_text":"### 菜单","_structured":{"success":true,"data":{"categories":
                [{"name":"饮品","meals":[{"code":"1001"}]}],
                "meals":{"1001":{"name":"可乐","currentPrice":"10"}}}}}
                """;
        List<McDonaldsMealOption> catalog = McDonaldsMealCatalog.loadAll(raw, objectMapper);
        assertEquals(1, catalog.size());
        assertEquals("1001", catalog.get(0).code());
        assertEquals("可乐", catalog.get(0).name());
    }

    @Test
    void loadAll_fromMarkdownPrices() {
        String raw = "{\"_text\":\"🥤 饮品\\n可乐 ¥10，雪碧 ¥10，优品豆浆 ¥10.5\"}";
        List<McDonaldsMealOption> catalog = McDonaldsMealCatalog.loadAll(raw, objectMapper);
        assertFalse(catalog.isEmpty());
        assertTrue(catalog.stream().anyMatch(o -> o.name().contains("可乐")));
    }

    @Test
    void displayText_returnsMarkdownBody() {
        String raw = "{\"_text\":\"### 麦当劳菜单\\n可乐 ¥10\"}";
        assertTrue(McDonaldsMealCatalog.displayText(raw, objectMapper).contains("可乐"));
    }

    @Test
    void displayText_formatsRawCategoriesJson() {
        String raw = """
                {"_text":"{\\"categories\\":[{\\"name\\":\\"人气热卖\\",\\"meals\\":[{\\"code\\":\\"1\\"}]}],
                \\"meals\\":{\\"1\\":{\\"name\\":\\"巨无霸\\",\\"currentPrice\\":\\"22\\"}}}"}
                """;
        String text = McDonaldsMealCatalog.displayText(raw, objectMapper);
        assertTrue(text.contains("巨无霸") || text.contains("人气热卖") || text.contains("餐品"));
        assertFalse(text.trim().startsWith("{"));
        assertFalse(text.contains("\"categories\""));
    }
}
