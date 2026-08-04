package com.example.demo.service.didi.impl;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Method;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DidiApiClient 地理编码解析单元测试（不发起 HTTP）。
 */
class DidiApiClientGeocodeTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void extractLocation_parsesWrappedTextWithLocationField() throws Exception {
        ObjectNode wrapper = objectMapper.createObjectNode();
        wrapper.put("_text", """
                {"data":{"pois":[{"name":"高桥云港","location":"120.022268,30.318366"}]}}""");

        JsonNode location = invokeExtractLocation(wrapper);

        assertEquals(120.022268, location.path("lng").asDouble(), 0.0001);
        assertEquals(30.318366, location.path("lat").asDouble(), 0.0001);
    }

    @Test
    void extractLocation_parsesStructuredPois() throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode data = root.putObject("data");
        ObjectNode poi = data.putArray("pois").addObject();
        poi.put("name", "西湖");
        poi.putObject("location").put("lng", 120.121358).put("lat", 30.222692);

        JsonNode location = invokeExtractLocation(root);

        assertEquals(120.121358, location.path("lng").asDouble(), 0.0001);
        assertEquals(30.222692, location.path("lat").asDouble(), 0.0001);
    }

    @Test
    void extractLocation_parsesDidiPoiArray() throws Exception {
        ObjectNode wrapper = objectMapper.createObjectNode();
        wrapper.set("items", objectMapper.readTree("""
                [{"display_name":"阿里巴巴高桥云港园区","location":{"lng":120.022268,"lat":30.318366}}]"""));

        JsonNode location = invokeExtractLocation(wrapper);

        assertEquals(120.022268, location.path("lng").asDouble(), 0.0001);
        assertEquals(30.318366, location.path("lat").asDouble(), 0.0001);
    }

    @Test
    void extractLocation_parsesTextWrappedPoiArray() throws Exception {
        ObjectNode wrapper = objectMapper.createObjectNode();
        wrapper.put("_text", """
                [{"display_name":"杭州西湖风景名胜区","location":{"lng":120.158108,"lat":30.241651}}]""");

        JsonNode location = invokeExtractLocation(wrapper);

        assertEquals(120.158108, location.path("lng").asDouble(), 0.0001);
        assertEquals(30.241651, location.path("lat").asDouble(), 0.0001);
    }

    @Test
    void isPlausibleForAddress_rejectsBeijingCoordsForNanjing() throws Exception {
        ObjectNode beijing = objectMapper.createObjectNode();
        beijing.put("lng", 116.306205);
        beijing.put("lat", 40.053061);

        assertFalse(invokeIsPlausible(beijing, "南京新街口"));
    }

    @Test
    void isPlausibleForAddress_acceptsNanjingCoords() throws Exception {
        ObjectNode nanjing = objectMapper.createObjectNode();
        nanjing.put("lng", 118.796);
        nanjing.put("lat", 32.060);

        assertTrue(invokeIsPlausible(nanjing, "南京新街口"));
    }

    private boolean invokeIsPlausible(ObjectNode location, String address) throws Exception {
        DidiApiClient client = new DidiApiClient(objectMapper, "http://localhost", "", false,
                Duration.ofSeconds(1), Duration.ofSeconds(1), null);
        Method method = DidiApiClient.class.getDeclaredMethod(
                "isPlausibleForAddress", JsonNode.class, String.class);
        method.setAccessible(true);
        return (boolean) method.invoke(client, location, address);
    }

    @Test
    void extractBestLocation_prefersScenicAreaOverLongjing() throws Exception {
        ObjectNode wrapper = objectMapper.createObjectNode();
        wrapper.put("_text", """
                [
                  {"display_name":"龙井村","location":{"lng":120.108532,"lat":30.220735}},
                  {"display_name":"杭州西湖风景名胜区","location":{"lng":120.158108,"lat":30.241651}}
                ]""");

        JsonNode location = invokeExtractBestLocation(wrapper, "杭州西湖风景名胜区");

        assertEquals(120.158108, location.path("lng").asDouble(), 0.0001);
        assertEquals(30.241651, location.path("lat").asDouble(), 0.0001);
    }

    private JsonNode invokeExtractBestLocation(ObjectNode input, String keyword) throws Exception {
        DidiApiClient client = new DidiApiClient(objectMapper, "http://localhost", "", false,
                Duration.ofSeconds(1), Duration.ofSeconds(1), null);
        Method method = DidiApiClient.class.getDeclaredMethod(
                "extractBestLocation", JsonNode.class, String.class);
        method.setAccessible(true);
        return (JsonNode) method.invoke(client, input, keyword);
    }

    private JsonNode invokeExtractLocation(ObjectNode input) throws Exception {
        DidiApiClient client = new DidiApiClient(objectMapper, "http://localhost", "", false,
                Duration.ofSeconds(1), Duration.ofSeconds(1), null);
        Method method = DidiApiClient.class.getDeclaredMethod("extractLocation", JsonNode.class);
        method.setAccessible(true);
        return (JsonNode) method.invoke(client, input);
    }
}
