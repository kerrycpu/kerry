package com.example.demo.service.culture;

/**
 * 文化关系图当前不可用（例如 PostgreSQL 未就绪或初始化失败）。
 */
public class CultureGraphUnavailableException extends RuntimeException {

    /**
     * 用原因说明构造异常。
     *
     * @param message 原因说明，如「图谱暂不可用」
     */
    public CultureGraphUnavailableException(String message) {
        super(message);
    }
}
