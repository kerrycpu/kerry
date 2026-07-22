package com.example.demo.agent.tool.impl;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 图片理解工具——调视觉模型描述图片内容。
 *
 * <p>直接注入 LlmClient（HTTP 层）而非 LlmService（编排层），避免循环依赖。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DescribeImageTool implements Tool {

    private final ContextMemory contextMemory;
    private final LlmClient llmClient;

    /**
     * {@inheritDoc}
     *
     * @return 工具名称 {@code describe_image}
     */
    @Override
    public String name() {
        return "describe_image";
    }

    /**
     * {@inheritDoc}
     *
     * @return 工具描述，供 LLM 判断何时调用
     */
    @Override
    public String description() {
        return "描述/理解用户发送的图片内容，返回图中有什么、写了什么文字、画面特征。"
                + "仅当用户本条消息包含图片时调用";
    }

    /**
     * 判断当前用户是否有暂存图片可供识别。
     *
     * @param userId      用户 ID
     * @param userMessage 用户消息文本
     * @return 存在暂存图片时返回 true
     */
    @Override
    public boolean supports(String userId, String userMessage) {
        return userId != null && contextMemory.getPendingImageBytes(userId) != null;
    }

    /**
     * {@inheritDoc}
     *
     * @param input LLM 传入参数
     * @return 图片描述文本
     */
    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    /**
     * 读取暂存图片并调用视觉模型生成描述。
     *
     * @param userId 当前用户 ID
     * @param input  LLM 传入参数，可含 {@code userId:xxx} 前缀
     * @return 图片描述；无图片或失败时返回提示信息
     */
    @Override
    /** LlmService(ToolRegistry) → 此方法：从 ContextMemory 取暂存图片 → LlmClient(视觉模型) → 返回描述文字 */
    public String execute(String userId, String input) {
        String resolvedUserId = resolveUserId(userId, input);
        byte[] imageBytes = contextMemory.getPendingImageBytes(resolvedUserId);
        if (imageBytes == null) {
            return "当前没有可用的图片数据，请让用户重新发送";
        }

        log.info("视觉模型理解图片, userId={}, 大小={}KB", resolvedUserId, imageBytes.length / 1024);
        try {
            return llmClient.call("请用不超过300个中文字符描述图片，覆盖关键文字、主要物体和场景。",
                    imageBytes).content();
        } catch (Exception e) {
            log.error("视觉模型调用失败: {}", e.getMessage());
            return "图片分析失败";
        }
    }

    private String resolveUserId(String sessionUserId, String input) {
        if (input != null && input.startsWith("userId:")) {
            int end = input.indexOf(' ', 7);
            return end > 0 ? input.substring(7, end) : input.substring(7);
        }
        return sessionUserId != null ? sessionUserId : input;
    }
}
