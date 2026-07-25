package com.example.demo.service.file;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SupportedFileTypes 白名单测试。
 */
class SupportedFileTypesTest {

    @Test
    void isSupported_acceptsPdfAndCodeFiles() {
        assertTrue(SupportedFileTypes.isSupported("report.pdf"));
        assertTrue(SupportedFileTypes.isSupported("Main.java"));
        assertFalse(SupportedFileTypes.isSupported("archive.zip"));
    }

    @Test
    void isTextFile_excludesBinaryFormats() {
        assertTrue(SupportedFileTypes.isTextFile("readme.md"));
        assertFalse(SupportedFileTypes.isTextFile("report.pdf"));
        assertFalse(SupportedFileTypes.isTextFile("doc.docx"));
    }
}
