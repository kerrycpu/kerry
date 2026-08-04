package com.example.demo.service.horoscope;

/**
 * 星座运势查询服务。
 */
public interface HoroscopeService {

    /**
     * 查询星座运势。
     *
     * @param sign      星座名，如「白羊座」「双鱼」；与 birthDate 二选一
     * @param birthDate 出生日期 yyyy-MM-dd，用于推算星座
     * @param type      运势类型：today、tomorrow、week、month、year
     * @return 查询结果
     */
    HoroscopeOutcome query(String sign, String birthDate, String type);
}
