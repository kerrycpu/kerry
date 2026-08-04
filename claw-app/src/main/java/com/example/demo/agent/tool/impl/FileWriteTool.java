package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.service.file.FileNames;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 文件生成 Tool：LLM 调用时将文字以文件形式发送给用户。
 */
@Component
public class FileWriteTool implements Tool {

    private final ContextMemory contextMemory;
    private final int maxBytes;

    /**
     * @param contextMemory 会话与外发文件暂存门面
     * @param maxBytes      允许生成的最大文件字节数
     */
    public FileWriteTool(ContextMemory contextMemory,
                         @Value("${agent.file.max-bytes:10485760}") int maxBytes) {
        this.contextMemory = contextMemory;
        this.maxBytes = maxBytes;
    }

    @Override
    public String name() {
        return "file_write";
    }

    @Override
    public String description() {
        return "将文字内容以文件形式发送给用户。用户要求导出、下载、发文件、生成文件时调用。"
                + "content 为文件内容，fileName 为文件名（如 report.md、answer.txt）";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "content", Map.of("type", "string", "description", "文件文字内容"),
                        "fileName", Map.of("type", "string", "description", "文件名，如 report.md")
                ),
                "required", List.of("content", "fileName")
        );
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    @Override
    public String execute(String userId, String input) {
        if (userId == null) {
            return "错误：无法确定用户，文件未发送";
        }

        String content = ToolJson.field(input, "content");
        String fileName = FileNames.sanitize(ToolJson.field(input, "fileName"));
        if (content.isBlank()) {
            return "错误：文件内容不能为空";
        }

        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            return "错误：文件内容过大（最大 " + (maxBytes / 1024 / 1024) + "MB）";
        }

        contextMemory.saveOutboundFile(userId, bytes, fileName);
        return "文件 " + fileName + " 已生成，将随本轮回复发送";
    }
}
