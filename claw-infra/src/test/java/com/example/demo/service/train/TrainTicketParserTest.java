package com.example.demo.service.train;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TrainTicketParser 余票行解析与有票优先排序测试。
 */
class TrainTicketParserTest {

    @Test
    void parsesAndFiltersTickets() {
        String row = ticketRow("G657", "10:47", "16:52", "06:05",
                "--", "--", "--", "--", "有", "有", "有");

        List<String> lines = TrainTicketParser.parseAndFormat(List.of(row), "G", 5);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("G657"));
        assertTrue(lines.get(0).contains("10:47→16:52"));
        assertTrue(lines.get(0).contains("二等:有"));
    }

    @Test
    void filtersByTrainType() {
        String gRow = ticketRow("G100", "08:00", "12:00", "04:00",
                "--", "--", "--", "--", "有", "有", "--");
        String dRow = ticketRow("D321", "09:00", "13:00", "04:00",
                "--", "--", "--", "--", "有", "有", "--");

        List<String> lines = TrainTicketParser.parseAndFormat(List.of(gRow, dRow), "D", 5);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("D321"));
    }

    @Test
    void prefersAvailableHighSpeedOverSoldOutOvernight() {
        String soldOutK = ticketRow("K4915", "00:21", "04:34", "04:13",
                "--", "--", "--", "--", "--", "--", "--");
        String soldOutZ = ticketRow("Z175", "00:08", "04:01", "03:53",
                "--", "--", "--", "--", "--", "--", "--");
        String availableG = ticketRow("G7001", "07:00", "08:30", "01:30",
                "--", "--", "--", "--", "12", "有", "--");

        List<String> lines = TrainTicketParser.parseAndFormat(
                List.of(soldOutZ, soldOutK, availableG), "", 2);

        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("G7001"), "有票高铁应排第一: " + lines);
        assertTrue(lines.get(0).contains("二等:12"));
    }

    @Test
    void showsHardSeatForConventionalTrains() {
        String kRow = ticketRow("K335", "01:00", "06:00", "05:00",
                "--", "5", "有", "20", "--", "--", "--");

        List<String> lines = TrainTicketParser.parseAndFormat(List.of(kRow), "K", 5);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("硬卧:有"));
        assertTrue(lines.get(0).contains("硬座:20"));
        assertTrue(lines.get(0).contains("无座:5"));
        assertFalse(lines.get(0).contains("二等"));
    }

    /**
     * 构造与 12306 字段下标一致的管道行（至商务座 index 32）。
     */
    private static String ticketRow(
            String code, String start, String arrive, String duration,
            String softSleeper, String noSeat, String hardSleeper, String hardSeat,
            String second, String first, String business) {
        String[] fields = new String[33];
        for (int i = 0; i < fields.length; i++) {
            fields[i] = "";
        }
        fields[0] = "x";
        fields[1] = "预订";
        fields[2] = "trainNo";
        fields[3] = code;
        fields[8] = start;
        fields[9] = arrive;
        fields[10] = duration;
        fields[11] = "Y";
        fields[23] = softSleeper;
        fields[26] = noSeat;
        fields[28] = hardSleeper;
        fields[29] = hardSeat;
        fields[30] = second;
        fields[31] = first;
        fields[32] = business;
        return String.join("|", fields);
    }
}
