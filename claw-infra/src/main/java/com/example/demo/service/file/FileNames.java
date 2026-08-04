package com.example.demo.service.file;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * 出站文件名规范化，防止路径穿越与非法字符。
 */
public final class FileNames {

    private static final int MAX_LENGTH = 120;
    private static final String DEFAULT_NAME = "file.txt";

    private FileNames() {
    }

    /**
     * 保留 basename，去除路径分隔符与危险字符。
     *
     * @param raw 原始文件名（可能来自 LLM）
     * @return 安全文件名；无效时返回 {@value #DEFAULT_NAME}
     */
    public static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_NAME;
        }
        String normalized = raw.replace('\\', '/').trim();
        Path path = Paths.get(normalized);
        String base = path.getFileName() == null ? "" : path.getFileName().toString();
        base = base.replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fff]", "_");
        if (base.isBlank() || ".".equals(base) || "..".equals(base)) {
            return DEFAULT_NAME;
        }
        if (base.length() > MAX_LENGTH) {
            base = base.substring(0, MAX_LENGTH);
        }
        if (!base.contains(".")) {
            base = base + ".txt";
        }
        return base;
    }

    /**
     * @param fileName 文件名
     * @return 小写后缀；无后缀时返回空字符串
     */
    public static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
