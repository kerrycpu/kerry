package com.example.demo.service.culture;

/**
 * 请求的文化图节点不存在（例如未知的视野 {@code parentId}）。
 */
public class CultureGraphNotFoundException extends RuntimeException {

    /**
     * 用缺失的节点 id 构造异常。
     *
     * @param parentId 未找到的节点 id
     */
    public CultureGraphNotFoundException(String parentId) {
        super(parentId);
    }
}
