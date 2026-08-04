package com.example.demo.service.image;

import java.util.List;

/**
 * AI 生图单次调用结果。
 *
 * @param ok           是否成功
 * @param imageBytes   生成并下载后的图片字节；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record GenerationResult(boolean ok, List<byte[]> imageBytes, String errorMessage) {

    /**
     * 构造成功结果。
     *
     * @param imageBytes 图片字节列表
     * @return 成功 outcome
     */
    public static GenerationResult success(List<byte[]> imageBytes) {
        return new GenerationResult(true, imageBytes, null);
    }

    /**
     * 构造失败结果。
     *
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static GenerationResult failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：生图失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new GenerationResult(false, List.of(), normalized);
    }
}
