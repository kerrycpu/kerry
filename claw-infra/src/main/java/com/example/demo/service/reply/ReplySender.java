package com.example.demo.service.reply;

import java.io.IOException;

/**
 * Skill / Tool 向用户发送消息的薄接口。
 *
 * <p>解耦 {@link com.github.wechat.ilink.sdk.ILinkClient} 具体类，便于录制回复写入短期记忆。</p>
 */
public interface ReplySender {

    /**
     * 发送文字消息。
     *
     * @param userId 用户 ID
     * @param text   正文
     */
    void sendText(String userId, String text) throws IOException;

    /**
     * 发送图片。
     *
     * @param userId   用户 ID
     * @param data     图片字节
     * @param fileName 文件名
     * @param caption  说明
     */
    void sendImage(String userId, byte[] data, String fileName, String caption) throws IOException;

    /**
     * 发送文件。
     *
     * @param userId   用户 ID
     * @param data     文件字节
     * @param fileName 文件名
     * @param caption  说明
     */
    void sendFile(String userId, byte[] data, String fileName, String caption) throws IOException;

    /**
     * 是否支持 TTS 语音文件等 iLink 特有出站能力。
     *
     * @return 桌面等非微信通道为 {@code false}
     */
    default boolean supportsVoiceFile() {
        return false;
    }

    /**
     * 是否支持 LLM 边生成边下发文本增量（真流式）。
     *
     * @return 桌面 NDJSON 通道为 true
     */
    default boolean supportsLiveTextStream() {
        return false;
    }

    /**
     * 下发一段文本增量（不缓冲整段）。
     *
     * @param userId 用户 ID
     * @param delta  增量文字
     * @throws IOException 写出失败
     */
    default void sendTextDelta(String userId, String delta) throws IOException {
        // 默认忽略；非流式通道仍走 {@link #sendText}
    }

    /**
     * 下发一段思考/推理增量（桌面「思考过程」面板）。
     *
     * @param userId 用户 ID
     * @param delta  增量思考文字
     * @throws IOException 写出失败
     */
    default void sendThinkingDelta(String userId, String delta) throws IOException {
        // 默认忽略
    }

    /**
     * 本轮是否已通过 {@link #sendTextDelta} 下发过正文。
     *
     * @return 已流式下发过则为 true
     */
    default boolean hasStreamedText() {
        return false;
    }
}
