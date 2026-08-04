package com.example.demo.service.train;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 解析 12306 leftTicket 接口返回的管道分隔余票行。
 *
 * <p>截断前按「有余票优先 → G/D 优先 → 发车时间」排序，避免凌晨无票普速占满 limit。</p>
 */
public final class TrainTicketParser {

    private static final int IDX_TRAIN_CODE = 3;
    private static final int IDX_START_TIME = 8;
    private static final int IDX_ARRIVE_TIME = 9;
    private static final int IDX_DURATION = 10;
    private static final int IDX_SOFT_SLEEPER = 23;
    private static final int IDX_NO_SEAT = 26;
    private static final int IDX_HARD_SLEEPER = 28;
    private static final int IDX_HARD_SEAT = 29;
    private static final int IDX_SECOND_SEAT = 30;
    private static final int IDX_FIRST_SEAT = 31;
    private static final int IDX_BUSINESS_SEAT = 32;

    private TrainTicketParser() {
    }

    /**
     * 解析 result 数组中的余票条目。
     *
     * @param encodedRows 12306 返回的 result 字符串列表
     * @param trainFilter 车次筛选，如 G、GD；空表示不限
     * @param limit       最多条数；0 表示不限
     * @return 格式化文本行
     */
    public static List<String> parseAndFormat(List<String> encodedRows, String trainFilter, int limit) {
        List<ParsedTicket> tickets = new ArrayList<>();
        for (String encodedRow : encodedRows) {
            ParsedTicket ticket = parseOne(encodedRow);
            if (ticket == null) {
                continue;
            }
            if (!matchesFilter(ticket.trainCode(), trainFilter)) {
                continue;
            }
            tickets.add(ticket);
        }
        tickets.sort(TICKET_ORDER);
        List<String> lines = new ArrayList<>();
        for (ParsedTicket ticket : tickets) {
            if (limit > 0 && lines.size() >= limit) {
                break;
            }
            lines.add(ticket.formatLine());
        }
        return lines;
    }

    private static final Comparator<ParsedTicket> TICKET_ORDER = Comparator
            .comparing((ParsedTicket t) -> !t.hasAvailable())
            .thenComparingInt(ParsedTicket::classRank)
            .thenComparing(ParsedTicket::startTime);

    private static ParsedTicket parseOne(String encodedRow) {
        if (encodedRow == null || encodedRow.isBlank()) {
            return null;
        }
        String row = decodeRow(encodedRow);
        String[] fields = row.split("\\|", -1);
        if (fields.length <= IDX_BUSINESS_SEAT) {
            return null;
        }
        String trainCode = field(fields, IDX_TRAIN_CODE);
        if (trainCode.isBlank()) {
            return null;
        }
        return new ParsedTicket(
                trainCode,
                field(fields, IDX_START_TIME),
                field(fields, IDX_ARRIVE_TIME),
                field(fields, IDX_DURATION),
                field(fields, IDX_BUSINESS_SEAT),
                field(fields, IDX_FIRST_SEAT),
                field(fields, IDX_SECOND_SEAT),
                field(fields, IDX_SOFT_SLEEPER),
                field(fields, IDX_HARD_SLEEPER),
                field(fields, IDX_HARD_SEAT),
                field(fields, IDX_NO_SEAT));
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
        char first = Character.toUpperCase(trainCode.charAt(0));
        return trainFilter.toUpperCase().indexOf(first) >= 0;
    }

    private static String field(String[] fields, int index) {
        return index < fields.length ? fields[index] : "";
    }

    /**
     * 单趟车次解析结果。
     */
    record ParsedTicket(
            String trainCode,
            String startTime,
            String arriveTime,
            String duration,
            String business,
            String first,
            String second,
            String softSleeper,
            String hardSleeper,
            String hardSeat,
            String noSeat) {

        /**
         * @return 任一席别有票
         */
        boolean hasAvailable() {
            return isAvailable(business) || isAvailable(first) || isAvailable(second)
                    || isAvailable(softSleeper) || isAvailable(hardSleeper)
                    || isAvailable(hardSeat) || isAvailable(noSeat);
        }

        /**
         * G/C=0，D=1，其它=2。
         *
         * @return 类型优先级
         */
        int classRank() {
            if (trainCode == null || trainCode.isBlank()) {
                return 3;
            }
            char c = Character.toUpperCase(trainCode.charAt(0));
            if (c == 'G' || c == 'C') {
                return 0;
            }
            if (c == 'D') {
                return 1;
            }
            return 2;
        }

        /**
         * @return 展示行
         */
        String formatLine() {
            StringBuilder seats = new StringBuilder();
            appendSeat(seats, "商务", business);
            appendSeat(seats, "一等", first);
            appendSeat(seats, "二等", second);
            appendSeat(seats, "软卧", softSleeper);
            appendSeat(seats, "硬卧", hardSleeper);
            appendSeat(seats, "硬座", hardSeat);
            appendSeat(seats, "无座", noSeat);
            String seatText = seats.isEmpty() ? " 余票:无" : seats.toString();
            return trainCode
                    + " " + startTime + "→" + arriveTime
                    + " 历时" + duration
                    + seatText;
        }

        private static void appendSeat(StringBuilder sb, String label, String value) {
            if (value == null || value.isBlank() || "--".equals(value)) {
                return;
            }
            sb.append(' ').append(label).append(':').append(value);
        }

        private static boolean isAvailable(String value) {
            if (value == null || value.isBlank()) {
                return false;
            }
            String v = value.trim();
            if ("--".equals(v) || "无".equals(v) || "*".equals(v)) {
                return false;
            }
            if ("有".equals(v)) {
                return true;
            }
            try {
                return Integer.parseInt(v) > 0;
            } catch (NumberFormatException e) {
                return false;
            }
        }
    }
}
