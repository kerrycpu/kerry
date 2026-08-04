package com.example.demo.service.sms;

/**
 * 短信 OTP 暂存接口（实现可在 Agent Memory 层）。
 */
public interface SmsOtpStore {

    /**
     * 保存 OTP。
     *
     * @param phone  手机号
     * @param userId 关联用户 ID
     * @param code   验证码
     */
    void save(String phone, String userId, String code);

    /**
     * 校验并消费 OTP。
     *
     * @param phone 手机号
     * @param code  用户输入
     * @return true 校验通过
     */
    boolean verifyAndConsume(String phone, String code);

    /**
     * 是否仍在重发冷却期。
     *
     * @param phone 手机号
     * @return true 不可重发
     */
    boolean isInCooldown(String phone);
}
