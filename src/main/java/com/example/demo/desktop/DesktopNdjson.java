package com.example.demo.desktop;

/**
 * 桌面端 NDJSON 流式事件：一行一个 JSON 对象。
 *
 * <p>用于 {@code POST /api/desktop/chat/stream} 响应体，前端按行解析。</p>
 *
 * @param type    事件类型：{@code status} / {@code thinking} / {@code delta} / {@code done} / {@code error} / {@code image} / {@code file}
 * @param message 状态或错误说明（{@code status}、{@code error} 使用）；附件文件名（{@code image}、{@code file} 使用）
 * @param content 文字片段或完整回复（{@code thinking}、{@code delta}、{@code done} 使用）；附件 base64 数据（{@code image}、{@code file} 使用）
 */
public record DesktopNdjson(String type, String message, String content) {

    /**
     * 阶段状态事件。
     *
     * @param message 阶段说明，如 {@code accepted}、{@code thinking}
     * @return NDJSON 事件
     */
    public static DesktopNdjson status(String message) {
        return new DesktopNdjson("status", message, null);
    }

    /**
     * 模型思考/推理增量（如 {@code reasoning_content}）。
     *
     * @param content 本段思考文字
     * @return NDJSON 事件
     */
    public static DesktopNdjson thinking(String content) {
        return new DesktopNdjson("thinking", null, content);
    }

    /**
     * 增量文字事件。
     *
     * @param content 本段新增文字
     * @return NDJSON 事件
     */
    public static DesktopNdjson delta(String content) {
        return new DesktopNdjson("delta", null, content);
    }

    /**
     * 本轮结束事件。
     *
     * @param content 完整回复文字
     * @return NDJSON 事件
     */
    public static DesktopNdjson done(String content) {
        return new DesktopNdjson("done", null, content);
    }

    /**
     * 错误事件。
     *
     * @param message 错误说明
     * @return NDJSON 事件
     */
    public static DesktopNdjson error(String message) {
        return new DesktopNdjson("error", message, null);
    }

    /**
     * 图片附件事件。
     *
     * @param fileName 文件名
     * @param base64   图片二进制 base64 编码
     * @return NDJSON 事件
     */
    public static DesktopNdjson image(String fileName, String base64) {
        return new DesktopNdjson("image", fileName, base64);
    }

    /**
     * 文件附件事件。
     *
     * @param fileName 文件名
     * @param base64   文件二进制 base64 编码
     * @return NDJSON 事件
     */
    public static DesktopNdjson file(String fileName, String base64) {
        return new DesktopNdjson("file", fileName, base64);
    }

    /**
     * 序列化为单行 NDJSON（末尾带换行）。
     *
     * @return 单行 JSON 字符串 + {@code \n}
     */
    public String toLine() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"").append(escape(type)).append('"');
        if (message != null) {
            sb.append(",\"message\":\"").append(escape(message)).append('"');
        }
        if (content != null) {
            sb.append(",\"content\":\"").append(escape(content)).append('"');
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
