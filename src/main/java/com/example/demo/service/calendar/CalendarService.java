package com.example.demo.service.calendar;

/**
 * 万年历查询服务。
 */
public interface CalendarService {

    /**
     * 查询指定日期的农历、节假日、宜忌。
     *
     * @param date 日期 yyyy-MM-dd
     * @return 日历结果
     */
    CalendarOutcome query(String date);
}
