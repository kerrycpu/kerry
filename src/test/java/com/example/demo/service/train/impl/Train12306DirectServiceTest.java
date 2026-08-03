package com.example.demo.service.train.impl;

import com.example.demo.service.train.StationRegistry;
import com.example.demo.service.train.TrainQueryOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Train12306DirectService 参数校验与结果映射测试。
 */
class Train12306DirectServiceTest {

    private final Train12306ApiClient apiClient = mock(Train12306ApiClient.class);
    private final StationRegistry stationRegistry = mock(StationRegistry.class);
    private Train12306DirectService service;

    @BeforeEach
    void setUp() {
        service = new Train12306DirectService(apiClient, stationRegistry, true);
    }

    @Test
    void rejectsMissingStations() {
        var outcome = service.query(" ", "上海", "2026-07-24", "", 5);
        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("出发站"));
        verifyNoInteractions(apiClient);
    }

    @Test
    void rejectsInvalidDateFormat() {
        var outcome = service.query("北京", "上海", "07-24", "", 5);
        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("yyyy-MM-dd"));
    }

    @Test
    void mapsStationNotFoundError() {
        when(stationRegistry.resolveCode("未知城")).thenReturn(Optional.empty());
        when(stationRegistry.resolveCode("上海")).thenReturn(Optional.of("SHH"));

        var outcome = service.query("未知城", "上海", "2026-07-24", "", 3);

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("未找到对应车站"));
        verifyNoInteractions(apiClient);
    }

    @Test
    void returnsFormattedTickets() {
        when(stationRegistry.resolveCode("北京南")).thenReturn(Optional.of("VNP"));
        when(stationRegistry.resolveCode("上海虹桥")).thenReturn(Optional.of("AOH"));
        String[] fields = new String[33];
        java.util.Arrays.fill(fields, "");
        fields[0] = "x";
        fields[1] = "预订";
        fields[2] = "id";
        fields[3] = "G1";
        fields[8] = "06:30";
        fields[9] = "11:24";
        fields[10] = "04:54";
        fields[11] = "Y";
        fields[30] = "有";
        fields[31] = "有";
        fields[32] = "有";
        when(apiClient.queryTicketRows("VNP", "AOH", "2026-07-24"))
                .thenReturn(List.of(String.join("|", fields)));

        var outcome = service.query("北京南", "上海虹桥", "2026-07-24", "G", 2);

        assertTrue(outcome.ok());
        assertTrue(outcome.text().contains("G1"));
    }

    @Test
    void mapsApiFailure() {
        when(stationRegistry.resolveCode(anyString())).thenReturn(Optional.of("VNP"));
        when(apiClient.queryTicketRows(anyString(), anyString(), anyString()))
                .thenThrow(new Train12306ApiClient.Train12306ApiException("12306 暂时不可用"));

        var outcome = service.query("北京南", "上海虹桥", "2026-07-24", "", 3);

        assertFalse(outcome.ok());
        assertTrue(outcome.errorMessage().contains("12306 暂时不可用"));
    }
}
