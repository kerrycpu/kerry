package com.example.demo.service.invoice;

import java.util.ArrayList;
import java.util.List;

/**
 * 发票字段本地格式校验。
 *
 * <p>不连接税务局，仅根据国标规则校验字段格式。</p>
 */
public final class InvoiceFieldValidator {

    private InvoiceFieldValidator() {}

    /**
     * 校验发票记录的所有字段格式。
     *
     * @param record 发票记录
     * @return 告警列表，空列表表示格式通过
     */
    public static List<String> check(InvoiceRecord record) {
        List<String> warnings = new ArrayList<>();

        // 发票代码：10位（旧版）或12位（新版）；数电票可为空
        String code = record.invoiceCode();
        if (code.isBlank()) {
            // 数电票可能没有发票代码，只有号码
            if (record.invoiceNum().length() != 20) {
                warnings.add("发票代码为空");
            }
        } else if (code.length() != 10 && code.length() != 12) {
            warnings.add("发票代码位数异常（应为10或12位，实际" + code.length() + "位）");
        } else if (!code.matches("\\d+")) {
            warnings.add("发票代码应全为数字");
        }

        // 发票号码：传统发票8位，数电票20位
        String num = record.invoiceNum();
        if (num.isBlank()) {
            warnings.add("发票号码为空");
        } else if (num.length() == 20) {
            // 数电票/全电票：20位号码，不校验位数
            if (!num.matches("\\d+")) warnings.add("发票号码应全为数字");
        } else if (num.length() != 8) {
            warnings.add("发票号码位数异常（应为8位或20位，实际" + num.length() + "位）");
        } else if (!num.matches("\\d+")) {
            warnings.add("发票号码应全为数字");
        }

        // 校验码（电子发票必填）：6位
        String check = record.checkCode();
        if (!check.isBlank()) {
            if (check.length() != 6) {
                warnings.add("校验码位数异常（应为6位）");
            } else if (!check.matches("\\d+")) {
                warnings.add("校验码应全为数字");
            }
        }

        // 金额：应为正数
        String amount = record.totalAmount();
        if (amount.isBlank()) {
            warnings.add("发票金额为空");
        } else {
            try {
                double d = Double.parseDouble(amount);
                if (d <= 0) warnings.add("发票金额应大于0");
            } catch (NumberFormatException e) {
                warnings.add("发票金额格式异常");
            }
        }

        // 日期
        if (record.invoiceDate().isBlank()) {
            warnings.add("开票日期为空");
        } else if (!record.invoiceDate().matches("\\d{4}年\\d{2}月\\d{2}日")
                && !record.invoiceDate().matches("\\d{4}-\\d{2}-\\d{2}")) {
            warnings.add("开票日期格式异常: " + record.invoiceDate());
        }

        return warnings;
    }
}
