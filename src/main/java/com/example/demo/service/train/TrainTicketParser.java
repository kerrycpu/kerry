package com.example.demo.service.train;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 解析 12306 leftTicket 接口返回的管道分隔余票行。
 */
public final class TrainTicketParser {

    private static final int IDX_TRAIN_CODE = 3;
    private static final int IDX_START_TIME = 8;
    private static final int IDX_ARRIVE_TIME = 9;
    private static final int IDX_DURATION = 10;
    private static final int IDX_SECOND_SEAT = 30;
    private static final int IDX_FIRST_SEAT = 31;
    private static final int IDX_BUSINESS_SEAT = 32;

    private TrainTicketParser() {
    }

    /**
     * 解析 result 数组中的余票条目。
     *
     * @param encodedRows 12306 返回的 result 字符串列表
     * @param trainFilter 车次筛选，如 G；空表示不限
     * @param limit       最多条数；0 表示不限
     * @return 格式化文本行
     */
    public static List<String> parseAndFormat(List<String> encodedRows, String trainFilter, int limit) {
        List<String> lines = new ArrayList<>();
        for (String encodedRow : encodedRows) {
            if (limit > 0 && lines.size() >= limit) {
                break;
            }
            String row = decodeRow(encodedRow);
            String[] fields = row.split("\\|", -1);
            if (fields.length <= IDX_BUSINESS_SEAT) {
                continue;
            }
            String trainCode = field(fields, IDX_TRAIN_CODE);
            if (!matchesFilter(trainCode, trainFilter)) {
                continue;
            }
            lines.add(formatTicket(fields));
        }
        return lines;
    }

    private static String decodeRow(String encodedRow) {
        try {
            return URLDecoder.decode(encodedRow, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return encodedRow;
        }
    }

    private static boolean matchesFilter(String trainCode, String trainFilter) {
        if (trainFilter == null || trainFilter.isBlank() || trainCode.isBlank()) {
            return true;
        }
        char first = trainCode.charAt(0);
        return trainFilter.indexOf(first) >= 0;
    }

    private static String formatTicket(String[] fields) {
        return field(fields, IDX_TRAIN_CODE)
                + " " + field(fields, IDX_START_TIME) + "→" + field(fields, IDX_ARRIVE_TIME)
                + " 历时" + field(fields, IDX_DURATION)
                + " 二等:" + seat(field(fields, IDX_SECOND_SEAT))
                + " 一等:" + seat(field(fields, IDX_FIRST_SEAT))
                + " 商务:" + seat(field(fields, IDX_BUSINESS_SEAT));
    }

    private static String seat(String value) {
        if (value == null || value.isBlank() || "--".equals(value) || "无".equals(value)) {
            return "--";
        }
        return value;
    }

    private static String field(String[] fields, int index) {
        return index < fields.length ? fields[index] : "";
    }
}
