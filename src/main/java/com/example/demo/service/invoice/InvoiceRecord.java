package com.example.demo.service.invoice;

import java.util.Map;

/**
 * 增值税发票 OCR 识别结果。
 *
 * @param invoiceCode  发票代码（10或12位）
 * @param invoiceNum   发票号码（8位）
 * @param invoiceDate  开票日期（yyyy-MM-dd）
 * @param totalAmount  金额（不含税）
 * @param checkCode    校验码（6位）
 * @param sellerName   销售方名称
 * @param sellerTaxNo  销售方纳税人识别号
 * @param buyerName    购买方名称
 * @param buyerTaxNo   购买方纳税人识别号
 * @param invoiceType  发票类型（增值税电子普通发票 等）
 * @param rawFields    所有识别字段（原始JSON）
 */
public record InvoiceRecord(
        String invoiceCode,
        String invoiceNum,
        String invoiceDate,
        String totalAmount,
        String checkCode,
        String sellerName,
        String sellerTaxNo,
        String buyerName,
        String buyerTaxNo,
        String invoiceType,
        Map<String, String> rawFields
) {}
