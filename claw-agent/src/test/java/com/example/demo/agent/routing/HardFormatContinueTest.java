package com.example.demo.agent.routing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 硬格式白名单：仅绑定手机号 / OTP / Token。
 */
class HardFormatContinueTest {

    @Test
    void matchesPhoneInBindPhoneState() {
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "13812345678", "WAITING_BIND_PHONE"));
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "绑定\n[用户追加] 13900001111", "WAITING_BIND_PHONE"));
    }

    @Test
    void matchesOtpInBindOtpState() {
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "123456", "WAITING_BIND_OTP"));
    }

    @Test
    void rejectsSemanticRepliesEvenInBindState() {
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "取消", "WAITING_BIND_OTP"));
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "外送", "WAITING_BIND_PHONE"));
    }

    @Test
    void rejectsStoreSelectionDigit() {
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "1", "WAITING_STORE"));
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "1", "WAITING_ITEMS"));
    }
}
