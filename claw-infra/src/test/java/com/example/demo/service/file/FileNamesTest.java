package com.example.demo.service.file;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FileNames 文件名规范化测试。
 */
class FileNamesTest {

    @Test
    void sanitize_stripsPathTraversal() {
        assertEquals("passwd.txt", FileNames.sanitize("../../etc/passwd.txt"));
        assertEquals("report.md", FileNames.sanitize("C:\\tmp\\report.md"));
    }

    @Test
    void sanitize_defaultsWhenBlank() {
        assertEquals("file.txt", FileNames.sanitize(""));
        assertEquals("file.txt", FileNames.sanitize("   "));
    }

    @Test
    void sanitize_addsTxtWhenNoExtension() {
        assertEquals("notes.txt", FileNames.sanitize("notes"));
    }
}
