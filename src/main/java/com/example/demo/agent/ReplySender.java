package com.example.demo.agent;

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
}
