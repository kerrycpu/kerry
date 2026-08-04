package com.example.demo.service.file;

/**
 * 文件内容提取服务——按文件名后缀解析文件内容为纯文本。
 */
public interface FileExtractionService {

    /**
     * @param fileName 文件名（含后缀，如 contract.pdf）
     * @param fileBytes 文件二进制
     * @return 提取的文本内容（长文件自动截断 5000 字）
     */
    String extract(String fileName, byte[] fileBytes);

}
