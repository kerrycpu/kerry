package com.example.demo.agent.ocr;

/**
 * OCR 服务——从图片中提取文字
 */
public interface OcrService {

    /** 识别图片中的文字，返回文本 */
    String recognize(byte[] imageBytes);

}
