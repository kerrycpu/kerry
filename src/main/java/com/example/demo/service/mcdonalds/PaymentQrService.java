package com.example.demo.service.mcdonalds;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;

/**
 * 支付链接二维码 PNG 生成。
 */
@Service
public class PaymentQrService {

    /**
     * 将 URL 编码为 PNG 字节。
     *
     * @param url 支付链接
     * @return PNG bytes
     */
    public byte[] toPng(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("支付链接为空");
        }
        try {
            BitMatrix matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 320, 320);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成支付二维码失败: " + e.getMessage(), e);
        }
    }
}
