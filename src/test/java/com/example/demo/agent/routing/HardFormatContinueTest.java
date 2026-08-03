package com.example.demo.agent.routing;

import com.example.demo.agent.skill.mcdonalds.McDonaldsSession;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 硬格式白名单：仅绑定手机号 / OTP / Token。
 */
class HardFormatContinueTest {

    @Test
    void matchesPhoneInBindPhoneState() {
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "13812345678", McDonaldsSession.State.WAITING_BIND_PHONE.name()));
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "绑定\n[用户追加] 13900001111", McDonaldsSession.State.WAITING_BIND_PHONE.name()));
    }

    @Test
    void matchesOtpInBindOtpState() {
        assertTrue(HardFormatContinue.matchesMcdonaldsBind(
                "123456", McDonaldsSession.State.WAITING_BIND_OTP.name()));
    }

    @Test
    void rejectsSemanticRepliesEvenInBindState() {
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "取消", McDonaldsSession.State.WAITING_BIND_OTP.name()));
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "外送", McDonaldsSession.State.WAITING_BIND_PHONE.name()));
    }

    @Test
    void rejectsStoreSelectionDigit() {
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "1", McDonaldsSession.State.WAITING_STORE.name()));
        assertFalse(HardFormatContinue.matchesMcdonaldsBind(
                "1", McDonaldsSession.State.WAITING_ITEMS.name()));
    }
}
