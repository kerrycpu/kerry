package com.example.demo.service.invoice;

/**
 * 发票验真结果。
 *
 * @param success   是否验证通过
 * @param message   验证结果消息
 * @param frequency 历史查验次数
 * @param detail    详细信息（含作废/冲红标记）
 */
public record VerificationResult(
        boolean success,
        String message,
        String frequency,
        String detail
) {}
