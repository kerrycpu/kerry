package com.example.demo.service.translation;

/**
 * 翻译服务接口。
 */
public interface TranslationService {

    /**
     * 文本翻译。
     *
     * @param text 待翻译文本（最大 6000 字符）
     * @param from 源语言代码，auto 自动检测
     * @param to   目标语言代码，如 en、zh、ja
     * @return 翻译结果
     */
    TranslationOutcome translate(String text, String from, String to);
}
