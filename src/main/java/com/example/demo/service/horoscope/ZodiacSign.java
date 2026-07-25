package com.example.demo.service.horoscope;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 十二星座名称与极速数据 astroid 映射，支持生日推算星座。
 */
public final class ZodiacSign {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private static final Map<String, Integer> NAME_TO_ID = Map.ofEntries(
            Map.entry("白羊", 1),
            Map.entry("白羊座", 1),
            Map.entry("aries", 1),
            Map.entry("金牛", 2),
            Map.entry("金牛座", 2),
            Map.entry("taurus", 2),
            Map.entry("双子", 3),
            Map.entry("双子座", 3),
            Map.entry("gemini", 3),
            Map.entry("巨蟹", 4),
            Map.entry("巨蟹座", 4),
            Map.entry("cancer", 4),
            Map.entry("狮子", 5),
            Map.entry("狮子座", 5),
            Map.entry("leo", 5),
            Map.entry("处女", 6),
            Map.entry("处女座", 6),
            Map.entry("virgo", 6),
            Map.entry("天秤", 7),
            Map.entry("天秤座", 7),
            Map.entry("libra", 7),
            Map.entry("天蝎", 8),
            Map.entry("天蝎座", 8),
            Map.entry("scorpio", 8),
            Map.entry("射手", 9),
            Map.entry("射手座", 9),
            Map.entry("sagittarius", 9),
            Map.entry("摩羯", 10),
            Map.entry("摩羯座", 10),
            Map.entry("capricorn", 10),
            Map.entry("水瓶", 11),
            Map.entry("水瓶座", 11),
            Map.entry("aquarius", 11),
            Map.entry("双鱼", 12),
            Map.entry("双鱼座", 12),
            Map.entry("pisces", 12)
    );

    private static final String[] DISPLAY_NAMES = {
            "",
            "白羊座", "金牛座", "双子座", "巨蟹座", "狮子座", "处女座",
            "天秤座", "天蝎座", "射手座", "摩羯座", "水瓶座", "双鱼座"
    };

    private ZodiacSign() {}

    /**
     * 解析星座名或生日，返回 astroid（1–12）。
     *
     * @param sign      星座中文/英文名
     * @param birthDate 生日 yyyy-MM-dd
     * @return astroid；无法解析时 empty
     */
    public static Optional<Integer> resolveAstroid(String sign, String birthDate) {
        if (sign != null && !sign.isBlank()) {
            Integer id = NAME_TO_ID.get(sign.trim());
            if (id == null) {
                id = NAME_TO_ID.get(sign.trim().toLowerCase(Locale.ROOT));
            }
            if (id != null) {
                return Optional.of(id);
            }
        }
        if (birthDate != null && !birthDate.isBlank()) {
            return fromBirthDate(birthDate.trim());
        }
        return Optional.empty();
    }

    /**
     * @param astroid 1–12
     * @return 中文星座名
     */
    public static String displayName(int astroid) {
        if (astroid < 1 || astroid >= DISPLAY_NAMES.length) {
            return "未知星座";
        }
        return DISPLAY_NAMES[astroid];
    }

    /**
     * 根据月日推算 astroid（不考虑年份与闰年边界外的复杂历法）。
     *
     * @param birthDate yyyy-MM-dd
     * @return astroid
     */
    static Optional<Integer> fromBirthDate(String birthDate) {
        try {
            LocalDate date = LocalDate.parse(birthDate, DATE);
            return Optional.of(fromMonthDay(date.getMonthValue(), date.getDayOfMonth()));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    static int fromMonthDay(int month, int day) {
        return switch (month) {
            case 1 -> day <= 19 ? 10 : 11;
            case 2 -> day <= 18 ? 11 : 12;
            case 3 -> day <= 20 ? 12 : 1;
            case 4 -> day <= 19 ? 1 : 2;
            case 5 -> day <= 20 ? 2 : 3;
            case 6 -> day <= 21 ? 3 : 4;
            case 7 -> day <= 22 ? 4 : 5;
            case 8 -> day <= 22 ? 5 : 6;
            case 9 -> day <= 22 ? 6 : 7;
            case 10 -> day <= 23 ? 7 : 8;
            case 11 -> day <= 22 ? 8 : 9;
            case 12 -> day <= 21 ? 9 : 10;
            default -> 1;
        };
    }
}
