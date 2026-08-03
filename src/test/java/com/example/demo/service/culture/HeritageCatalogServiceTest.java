package com.example.demo.service.culture;

import com.example.demo.agent.skill.culture.HeritageEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HeritageCatalogService 查找测试。
 */
class HeritageCatalogServiceTest {

    private HeritageCatalogService catalog;

    @BeforeEach
    void setUp() {
        catalog = new HeritageCatalogService(new ObjectMapper());
        catalog.replaceAllForTests(List.of(
                new HeritageEntry(
                        "苏绣",
                        List.of("苏州刺绣"),
                        "传统技艺",
                        "江苏苏州",
                        "历史",
                        "特点",
                        "工艺",
                        "意义",
                        "相关",
                        "现代")));
    }

    @Test
    void findByName() {
        assertEquals("苏绣", catalog.findByNameOrAlias("苏绣").orElseThrow().name());
    }

    @Test
    void findByAlias() {
        assertEquals("苏绣", catalog.findByNameOrAlias("苏州刺绣").orElseThrow().name());
    }

    @Test
    void unknownEmpty() {
        assertTrue(catalog.findByNameOrAlias("不存在的项目").isEmpty());
    }
}
