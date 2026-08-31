package com.example.demo.agent.tool;

import java.util.List;
import java.util.Map;

/**
 * LLM 可调用的工具接口（OpenAI Function Calling 标准格式）。
 *
 * <p>Tool 是薄适配层：业务逻辑在 {@code service} 包，Tool 只负责描述与参数转发。</p>
 */
public interface Tool {

    String name();

    String description();

    /**
     * @return 工具参数的 JSON Schema（OpenAI Function Calling 格式）。
     *         返回 null 表示该工具不需要参数。
     */
    default Map<String, Object> parameters() {
        return null;
    }

    String execute(String input);

    default String execute(String userId, String input) {
        return execute(input);
    }

    /**
     * 带用户原文的执行入口（供 Skill 续聊等需要原文的 Tool）。
     *
     * @param userId      用户 ID
     * @param input       工具参数 JSON
     * @param userMessage 本轮用户原文；可为 null
     * @return 执行结果
     */
    default String execute(String userId, String input, String userMessage) {
        return execute(userId, input);
    }

    /**
     * 是否将工具暴露给 LLM。默认 {@code true}；仅有状态依赖（如暂存语音）的工具应覆写。
     */
    default boolean supports(String userMessage) {
        return true;
    }

    /**
     * 有状态工具可覆写以按用户上下文过滤；默认始终暴露。
     */
    default boolean supports(String userId, String userMessage) {
        return supports(userMessage);
    }

    /**
     * 首次成功后即禁用自身（同一会话内禁止重复调用）。
     * 适用场景：drawio create 成功后不再让 LLM 再次调用 drawio。
     */
    default boolean disableAfterFirstSuccess() {
        return false;
    }

    /**
     * 本工具成功后需要屏蔽的其他工具名列表。
     * 适用场景：kaiqiu 成功后屏蔽 web_search（避免 LLM 重复搜）。
     */
    default List<String> blocksOtherToolsOnSuccess() {
        return List.of();
    }

}
