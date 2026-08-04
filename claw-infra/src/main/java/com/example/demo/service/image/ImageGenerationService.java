package com.example.demo.service.image;

/**
 * AI 生图服务——根据提示词生成图片并下载字节。
 */
public interface ImageGenerationService {

    /**
     * 提交生图任务、轮询完成后下载图片。
     *
     * @param prompt 图片描述提示词
     * @return 生成结果；失败时 {@link GenerationResult#errorMessage()} 以「错误：」开头
     */
    GenerationResult generate(String prompt);
}
