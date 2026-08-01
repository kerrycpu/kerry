package com.example.demo.agent.tool.impl;

import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.tool.Tool;
import com.example.demo.service.invoice.InvoiceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 发票验真 Tool。
 *
 * <p>LLM 调用此工具验证用户刚发送的发票图片。
 * 图片从 {@link ImageFlowService} 的缓存中获取，不需要 LLM 传参。</p>
 */
@Slf4j
@Component
public class InvoiceVerifyTool implements Tool {

    private final InvoiceService invoiceService;
    private final ImageFlowService imageFlowService;

    public InvoiceVerifyTool(InvoiceService invoiceService, ImageFlowService imageFlowService) {
        this.invoiceService = invoiceService;
        this.imageFlowService = imageFlowService;
    }

    @Override
    public String name() {
        return "invoice_verify";
    }

    @Override
    public String description() {
        return "验证发票：识别用户刚发送的发票图片，提取发票代码、号码、金额、日期、"
                + "校验码、销售方/购买方信息，并进行格式校验。用户说查发票/验发票/发票真假时调用。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public String execute(String input) {
        return "错误：发票验证需要用户上下文，请重新发送消息";
    }

    @Override
    public String execute(String userId, String input) {
        // 从图片缓存中取最近的发票图片
        byte[] imageBytes = imageFlowService.takeLastImageBytes(userId);
        if (imageBytes == null || imageBytes.length == 0) {
            return "未找到发票图片。\n\n"
                    + "请先发送发票图片，然后说「帮我查一下这张发票的真假」。\n"
                    + "支持: 增值税专票、普票、电子发票、全电发票。";
        }

        log.info("InvoiceVerifyTool: userId={} imageSize={}KB", userId, imageBytes.length / 1024);
        try {
            return invoiceService.verify(imageBytes);
        } catch (Exception e) {
            log.error("InvoiceVerifyTool 异常: {}", e.getMessage());
            return "错误：发票验证失败 — " + e.getMessage();
        }
    }
}
