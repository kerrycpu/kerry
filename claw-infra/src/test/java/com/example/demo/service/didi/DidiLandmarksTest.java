package com.example.demo.service.didi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DidiLandmarks 地标与城市推断单元测试。
 */
class DidiLandmarksTest {

    @Test
    void inferCity_recognizesNanjingLandmarks() {
        assertEquals("南京", DidiLandmarks.inferCity("新街口").orElseThrow());
        assertEquals("南京", DidiLandmarks.inferCity("中山陵").orElseThrow());
    }

    @Test
    void inferCityOrDefault_usesLandmarkNotHangzhou() {
        assertEquals("南京", DidiLandmarks.inferCityOrDefault("新街口"));
    }

    @Test
    void enrichAddress_prefixesCityForLandmark() {
        assertEquals("南京新街口", DidiLandmarks.enrichAddress("新街口", ""));
        assertEquals("南京中山陵", DidiLandmarks.enrichAddress("中山陵", ""));
    }

    @Test
    void enrichAddress_keepsExistingCityPrefix() {
        assertEquals("南京新街口", DidiLandmarks.enrichAddress("南京新街口", ""));
    }

    @Test
    void geocodeKeywordVariants_includesCityPrefix() {
        assertTrue(DidiLandmarks.geocodeKeywordVariants("新街口").contains("南京新街口"));
    }

    @Test
    void enrichAddress_xihuUsesScenicArea() {
        assertEquals("杭州西湖风景名胜区", DidiLandmarks.enrichAddress("西湖", "杭州"));
        assertEquals("杭州西湖风景名胜区", DidiLandmarks.enrichAddress("杭州西湖", "杭州"));
    }

    @Test
    void enrichAddress_gaoqiaoUsesAlibabaCampus() {
        assertEquals("阿里巴巴高桥云港园区", DidiLandmarks.enrichAddress("高桥云港", "杭州"));
        assertEquals("阿里巴巴高桥云港园区", DidiLandmarks.enrichAddress("杭州高桥云港", "杭州"));
    }

    @Test
    void geocodeKeywordVariants_prefersCanonicalFirst() {
        assertEquals("杭州西湖风景名胜区",
                DidiLandmarks.geocodeKeywordVariants("杭州西湖").getFirst());
    }

    @Test
    void pinnedCoordinates_xihuScenicArea() {
        double[] coords = DidiLandmarks.pinnedCoordinates("杭州西湖风景名胜区").orElseThrow();
        assertEquals(120.158108, coords[0], 0.0001);
        assertEquals(30.241651, coords[1], 0.0001);
    }
}
