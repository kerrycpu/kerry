package com.example.demo.desktop;

/**
 * 桌面端流式聊天请求体。
 *
 * @param sessionId    客户端会话 ID（仅客户端侧标识，不作为 Agent 记忆主键）
 * @param message      用户输入文字
 * @param viaVoice     该条消息是否来自语音输入（ASR 识别）；true 时本轮回复优先 TTS 语音
 * @param imageBase64  用户附带图片（base64，无 data URL 前缀）
 * @param fileName     用户附带文件名（含后缀）
 * @param fileBase64   用户附带文件内容（base64）
 *                     <p>message / imageBase64 / fileBase64 至少其一非空；图片与文件可同时存在</p>
 * @param desktopToken 扫码绑定后颁发的长期凭证；也可由 {@code Authorization: Bearer} 注入
 */
public record DesktopChatRequest(String sessionId, String message, Boolean viaVoice,
                                 String imageBase64, String fileName, String fileBase64,
                                 String desktopToken) {

    /**
     * 是否按语音输入处理本轮。
     *
     * @return true 表示用户通过麦克风说话，回复应优先语音
     */
    public boolean voiceOrigin() {
        return Boolean.TRUE.equals(viaVoice);
    }

    /**
     * 是否携带图片。
     *
     * @return true 表示 imageBase64 非空
     */
    public boolean hasImage() {
        return imageBase64 != null && !imageBase64.isBlank();
    }

    /**
     * 是否携带文件。
     *
     * @return true 表示 fileName 与 fileBase64 均非空
     */
    public boolean hasFile() {
        return fileName != null && !fileName.isBlank()
                && fileBase64 != null && !fileBase64.isBlank();
    }

    /**
     * 在 body 未带 token 时用 Bearer 凭证补全。
     *
     * @param bearerToken 从 Authorization 头解析出的 token；可为空
     * @return 补全后的请求；body 已有非空 token 时返回自身
     */
    public DesktopChatRequest withDesktopTokenIfAbsent(String bearerToken) {
        if (desktopToken != null && !desktopToken.isBlank()) {
            return this;
        }
        if (bearerToken == null || bearerToken.isBlank()) {
            return this;
        }
        return new DesktopChatRequest(sessionId, message, viaVoice, imageBase64, fileName, fileBase64,
                bearerToken);
    }
}
