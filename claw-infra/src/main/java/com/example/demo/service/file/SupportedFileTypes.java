package com.example.demo.service.file;

import java.util.Locale;
import java.util.Set;

/**
 * 用户上传文件的白名单后缀。
 */
public final class SupportedFileTypes {

    private static final Set<String> SUPPORTED = Set.of(
            ".pdf", ".docx",
            ".txt", ".md", ".csv", ".json", ".xml", ".html", ".htm",
            ".java", ".js", ".ts", ".py", ".go", ".sql", ".yaml", ".yml", ".properties");

    private static final Set<String> TEXT = Set.of(
            ".txt", ".md", ".csv", ".json", ".xml", ".html", ".htm",
            ".java", ".js", ".ts", ".py", ".go", ".sql", ".yaml", ".yml", ".properties");

    private SupportedFileTypes() {}

    /**
     * @param fileName 文件名（含后缀）
     * @return 是否在支持列表内
     */
    public static boolean isSupported(String fileName) {
        String ext = extension(fileName);
        return ext != null && SUPPORTED.contains(ext);
    }

    /**
     * @param fileName 文件名（含后缀）
     * @return 是否按纯文本 UTF-8 读取（不含 pdf/docx）
     */
    public static boolean isTextFile(String fileName) {
        String ext = extension(fileName);
        return ext != null && TEXT.contains(ext);
    }

    /**
     * @return 供用户提示的支持格式说明
     */
    public static String supportedDescription() {
        return "PDF、DOCX、TXT/MD/CSV/JSON 及常见代码文件";
    }

    private static String extension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return null;
        }
        return fileName.substring(dot).toLowerCase(Locale.ROOT);
    }
}
