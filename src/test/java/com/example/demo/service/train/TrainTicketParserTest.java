package com.example.demo.service.train;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TrainTicketParser 余票行解析测试。
 */
class TrainTicketParserTest {

    @Test
    void parsesAndFiltersTickets() {
        String row = "x|预订|240000G65751|G657|VNP|AOH|VNP|AOH|10:47|16:52|06:05|Y"
                + "|||||||||||||||||有||有|有|17";

        List<String> lines = TrainTicketParser.parseAndFormat(List.of(row), "G", 5);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("G657"));
        assertTrue(lines.get(0).contains("10:47→16:52"));
        assertTrue(lines.get(0).contains("二等:有"));
    }

    @Test
    void filtersByTrainType() {
        String gRow = "x|预订|id|G100|VNP|AOH|VNP|AOH|08:00|12:00|04:00|Y"
                + "|||||||||||||||||有||有|有|";
        String dRow = "x|预订|id|D321|VNP|AOH|VNP|AOH|09:00|13:00|04:00|Y"
                + "|||||||||||||||||有||有|有|";

        List<String> lines = TrainTicketParser.parseAndFormat(List.of(gRow, dRow), "D", 5);

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("D321"));
    }
}
