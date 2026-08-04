package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.service.file.FileExtractionService;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 文件读取 Tool：解析 ContextMemory 中暂存的用户上传文件。
 */
@Component
public class FileReadTool implements Tool {

    private final ContextMemory contextMemory;
    private final FileExtractionService fileExtractor;

    /**
     * @param contextMemory  会话与文件暂存门面
     * @param fileExtractor  文件内容提取服务
     */
    public FileReadTool(ContextMemory contextMemory, FileExtractionService fileExtractor) {
        this.contextMemory = contextMemory;
        this.fileExtractor = fileExtractor;
    }

    @Override
    public String name() {
        return "file_read";
    }

    @Override
    public String description() {
        return "读取用户发送的文件内容。用户发了一个文件（如 PDF、Word、TXT）时调用，"
                + "返回文件中的文字内容供分析";
    }

    @Override
    public Map<String, Object> parameters() {
        return null;
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    /**
     * 仅有暂存文件时才暴露给 LLM（有状态工具）。
     */
    @Override
    public boolean supports(String userId, String userMessage) {
        return userId != null && contextMemory.hasPendingFile(userId);
    }

    @Override
    public String execute(String userId, String input) {
        if (userId == null) {
            return "错误：无法确定用户";
        }

        byte[] fileBytes = contextMemory.getPendingFileBytes(userId);
        String fileName = contextMemory.getPendingFileName(userId);
        if (fileBytes == null) {
            return "当前没有可读取的文件，请让用户重新发送";
        }

        return fileExtractor.extract(fileName, fileBytes);
    }
}
