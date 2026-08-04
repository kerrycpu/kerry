package com.example.demo.service.train;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * StationRegistry 站名解析测试。
 */
class StationRegistryTest {

    private static final String SAMPLE_JS = """
            var station_names ='@bjn|北京南|VNP|beijingnan|bjn|3|0357|北京|||@bji|北京|BJP|beijing|bj|2|0357|北京|||@iih|上海虹桥|AOH|shanghaihongqiao|shhq|0|0710|上海|||@iic|上海|SHH|shanghai|sh|1|0710|上海|||';

            """;

    private StationRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new StationRegistry(new RestTemplate(), "unused");
        registry.loadFromJs(SAMPLE_JS);
    }

    @Test
    void resolvesExactStationName() {
        assertEquals(Optional.of("VNP"), registry.resolveCode("北京南"));
        assertEquals(Optional.of("AOH"), registry.resolveCode("上海虹桥"));
    }

    @Test
    void resolvesCityNameToMainStation() {
        assertEquals(Optional.of("BJP"), registry.resolveCode("北京"));
        assertEquals(Optional.of("SHH"), registry.resolveCode("上海"));
    }

    @Test
    void resolvesTelecodeInput() {
        assertEquals(Optional.of("VNP"), registry.resolveCode("VNP"));
    }

    @Test
    void stripsTrailingStationSuffix() {
        assertEquals(Optional.of("VNP"), registry.resolveCode("北京南站"));
    }
}
