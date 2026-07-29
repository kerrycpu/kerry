package com.example.demo.agent.memory.rag;

/**
 * 知识库分块记录。
 *
 * @param docId      文档唯一标识（UUID）
 * @param docName    原始文件名
 * @param chunkIndex 分块序号（0-based）
 * @param content    分块文本
 * @param embedding  向量（768 维）
 * @param userId     上传用户（null = 全局知识库）
 */
public record KnowledgeChunk(
        String docId,
        String docName,
        int chunkIndex,
        String content,
        float[] embedding,
        String userId
) {}
