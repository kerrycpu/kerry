package com.example.demo.agent.tool;

/**
 * LLM 可调用的工具接口。
 *
 * <p>Tool 是薄适配层：业务逻辑应放在 {@code service} 包（如 {@code WeatherService}、
 * {@code SpeechService}、{@code VoicePreferenceService}），Tool 只负责意图匹配与参数转发。
 * TTS 发 MP3 由 {@code voice_reply}/{@code voice_repeat} 标记意图，{@code ReplyService} 执行。</p>
 */
public interface Tool {

    /** @return 工具名称，LLM 通过此名称调用 */
    String name();

    /** @return 工具描述，LLM 据此判断何时调用 */
    String description();

    /**
     * 执行工具。
     *
     * @param input LLM 传入的查询参数
     * @return 执行结果
     */
    String execute(String input);

    /**
     * 带会话 userId 的执行（ASR/识图等依赖暂存媒体）。
     *
     * <p>默认回退到 {@link #execute(String)}。</p>
     *
     * @param userId 当前用户 ID
     * @param input  LLM 传入的查询参数
     * @return 执行结果
     */
    default String execute(String userId, String input) {
        return execute(input);
    }

    /**
     * 判断工具结果是否可直接回复用户，无需再调 LLM 润色。
     *
     * @return 可直接回复时返回 true
     */
    default boolean directReply() {
        return false;
    }

    /**
     * 判断当前用户消息是否适合使用此工具。
     *
     * @param userMessage 用户消息文本
     * @return 适合使用时返回 true
     */
    default boolean supports(String userMessage) {
        return true;
    }

    /**
     * 结合用户 ID 判断工具是否可用（如 ASR 需有暂存语音数据）。
     *
     * <p>默认回退到 {@link #supports(String)}。</p>
     *
     * @param userId      当前用户 ID
     * @param userMessage 用户消息文本
     * @return 可用时返回 true
     */
    default boolean supports(String userId, String userMessage) {
        return supports(userMessage);
    }

}
