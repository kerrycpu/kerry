package com.example.demo.service.search;

import java.util.List;

/**
 * 图片搜索并下载后的结果。
 *
 * @param imageBytes   图片字节；失败时为空
 * @param errorMessage 失败原因，以「错误：」开头；成功时为 null
 */
public record ImageBytesOutcome(List<byte[]> imageBytes, String errorMessage) {

    /**
     * @param imageBytes 下载成功的图片字节
     * @return 成功 outcome
     */
    public static ImageBytesOutcome success(List<byte[]> imageBytes) {
        return new ImageBytesOutcome(imageBytes, null);
    }

    /**
     * @param message 错误提示
     * @return 失败 outcome
     */
    public static ImageBytesOutcome failure(String message) {
        String normalized = message == null || message.isBlank()
                ? "错误：图片搜索失败"
                : message.startsWith("错误：") ? message : "错误：" + message;
        return new ImageBytesOutcome(List.of(), normalized);
    }

    /**
     * @return 无错误时返回 true
     */
    public boolean ok() {
        return errorMessage == null;
    }
}
