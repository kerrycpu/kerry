package com.example.demo.service.sms.impl;

import com.example.demo.agent.memory.McDonaldsBindOtpStore;
import com.example.demo.service.sms.SmsVerificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;

/**
 * 开发/本地固定验证码短信服务（不发真实短信）。
 */
@Service
@Primary
public class FixedOtpSmsService implements SmsVerificationService {

    private final McDonaldsBindOtpStore otpStore;
    private final String fixedCode;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param otpStore   OTP 存储
     * @param fixedCode  固定验证码（local profile）
     */
    public FixedOtpSmsService(
            McDonaldsBindOtpStore otpStore,
            @Value("${sms.fixed.code:123456}") String fixedCode) {
        this.otpStore = otpStore;
        this.fixedCode = fixedCode == null || fixedCode.isBlank() ? "123456" : fixedCode.trim();
    }

    @Override
    public String sendOtp(String phone, String userId) {
        if (otpStore.isInCooldown(phone)) {
            return "验证码已发送，请稍后再试（60 秒内不可重复发送）。";
        }
        String code = fixedCode;
        otpStore.save(phone, userId, code);
        return "验证码已发送（开发模式固定为 " + maskCode(code) + "），请回复 6 位数字。";
    }

    @Override
    public boolean verifyOtp(String phone, String code) {
        return otpStore.verifyAndConsume(phone, code == null ? "" : code.trim());
    }

    private static String maskCode(String code) {
        if (code == null || code.length() < 2) {
            return "******";
        }
        return code.charAt(0) + "****" + code.charAt(code.length() - 1);
    }
}
