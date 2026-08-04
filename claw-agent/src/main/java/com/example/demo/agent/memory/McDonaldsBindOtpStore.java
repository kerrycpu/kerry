package com.example.demo.agent.memory;

import com.example.demo.service.sms.SmsOtpStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 麦当劳绑定短信 OTP 暂存（开发期 fixed provider 同样走此存储校验）。
 */
@Component
public class McDonaldsBindOtpStore implements SmsOtpStore {

    private record OtpEntry(String code, String userId, long expiresAtMillis, long lastSentMillis) {
    }

    private final Map<String, OtpEntry> byPhone = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration otpTtl;
    private final Duration cooldown;

    /**
     * @param clock     时钟
     * @param otpTtl    OTP 有效期
     * @param cooldown  重发冷却
     */
    public McDonaldsBindOtpStore(
            Clock clock,
            @Value("${sms.otp.ttl:PT5M}") Duration otpTtl,
            @Value("${sms.otp.cooldown:PT60S}") Duration cooldown) {
        this.clock = clock;
        this.otpTtl = otpTtl;
        this.cooldown = cooldown;
    }

    /**
     * 保存 OTP。
     *
     * @param phone  手机号
     * @param userId 微信用户 ID
     * @param code   验证码
     */
    public void save(String phone, String userId, String code) {
        long now = clock.millis();
        byPhone.put(phone, new OtpEntry(code, userId, now + otpTtl.toMillis(), now));
    }

    /**
     * 校验 OTP（一次性）。
     *
     * @param phone 手机号
     * @param code  用户输入验证码
     * @return true 校验通过
     */
    public boolean verifyAndConsume(String phone, String code) {
        OtpEntry entry = byPhone.get(phone);
        if (entry == null) {
            return false;
        }
        if (clock.millis() > entry.expiresAtMillis()) {
            byPhone.remove(phone);
            return false;
        }
        if (!entry.code().equals(code)) {
            return false;
        }
        byPhone.remove(phone);
        return true;
    }

    /**
     * 是否在冷却期内。
     *
     * @param phone 手机号
     * @return true 不可重发
     */
    public boolean isInCooldown(String phone) {
        OtpEntry entry = byPhone.get(phone);
        if (entry == null) {
            return false;
        }
        return clock.millis() - entry.lastSentMillis() < cooldown.toMillis();
    }

    /**
     * 读取 OTP 关联 userId。
     *
     * @param phone 手机号
     * @return userId
     */
    public Optional<String> userIdForPhone(String phone) {
        OtpEntry entry = byPhone.get(phone);
        return entry == null ? Optional.empty() : Optional.ofNullable(entry.userId());
    }

    /**
     * 清除手机号 OTP。
     *
     * @param phone 手机号
     */
    public void clearPhone(String phone) {
        if (phone != null) {
            byPhone.remove(phone);
        }
    }

    /**
     * 清除用户相关 OTP（按 phone 键遍历）。
     *
     * @param userId 用户 ID
     */
    public void clearByUserId(String userId) {
        if (userId == null) {
            return;
        }
        byPhone.entrySet().removeIf(e -> userId.equals(e.getValue().userId()));
    }
}
