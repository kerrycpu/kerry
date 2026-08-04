package com.example.demo.service.sms;

/**
 * 短信验证码服务（绑定麦当劳账号等）。
 */
public interface SmsVerificationService {

    /**
     * 发送 OTP 到手机号。
     *
     * @param phone  11 位手机号
     * @param userId 微信用户 ID
     * @return 用户可见提示（勿泄露验证码，fixed 模式除外）
     */
    String sendOtp(String phone, String userId);

    /**
     * 校验 OTP。
     *
     * @param phone 手机号
     * @param code  验证码
     * @return true 通过
     */
    boolean verifyOtp(String phone, String code);
}
