package com.example.demo.service.horoscope;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ZodiacSign 星座解析测试。
 */
class ZodiacSignTest {

    @Test
    void resolvesChineseSignName() {
        assertEquals(1, ZodiacSign.resolveAstroid("白羊座", "").orElseThrow());
        assertEquals(12, ZodiacSign.resolveAstroid("双鱼", "").orElseThrow());
    }

    @Test
    void resolvesBirthDate() {
        assertEquals(5, ZodiacSign.resolveAstroid("", "1995-08-08").orElseThrow());
        assertEquals(10, ZodiacSign.resolveAstroid("", "2000-01-10").orElseThrow());
    }

    @Test
    void returnsEmptyWhenUnresolved() {
        assertEquals(Optional.empty(), ZodiacSign.resolveAstroid("", ""));
        assertEquals(Optional.empty(), ZodiacSign.resolveAstroid("未知座", ""));
    }
}
