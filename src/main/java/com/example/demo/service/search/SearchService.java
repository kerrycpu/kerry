package com.example.demo.service.search;

/**
 * 联网搜索服务——网页搜索与图片搜索下载。
 */
public interface SearchService {

    /**
     * 搜索网页。
     *
     * @param query 搜索关键词
     * @return 搜索结果；失败时 errorMessage 以「错误：」开头
     */
    SearchOutcome search(String query);

    /**
     * 搜索图片并下载字节（Serper Images API + HTTP 下载）。
     *
     * @param query      图片搜索关键词
     * @param maxResults 最多下载张数
     * @return 图片字节；失败时 errorMessage 以「错误：」开头
     */
    ImageBytesOutcome searchAndDownloadImages(String query, int maxResults);
}
