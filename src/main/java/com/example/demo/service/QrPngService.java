package com.example.demo.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;

/**
 * 通用 URL 二维码 PNG 生成（ZXing 薄封装，与业务解耦）。
 */
@Service
public class QrPngService {

    /**
     * 将文本（通常为 URL）编码为 PNG 字节。
     *
     * @param content 二维码内容
     * @return PNG 字节数组
     * @throws IllegalArgumentException 内容为空时
     * @throws IllegalStateException    编码失败时
     */
    public byte[] toPng(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("二维码内容为空");
        }
        try {
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 320, 320);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成二维码失败: " + e.getMessage(), e);
        }
    }
}
