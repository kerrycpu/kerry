package com.example.demo.desktop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DesktopNdjsonTest {

    @Test
    void status_line_is_single_ndjson() {
        String line = DesktopNdjson.status("thinking").toLine();
        assertTrue(line.endsWith("\n"));
        assertTrue(line.contains("\"type\":\"status\""));
        assertTrue(line.contains("\"message\":\"thinking\""));
    }

    @Test
    void thinking_line_contains_content() {
        String line = DesktopNdjson.thinking("先分析需求").toLine();
        assertTrue(line.contains("\"type\":\"thinking\""));
        assertTrue(line.contains("\"content\":\"先分析需求\""));
    }

    @Test
    void delta_line_contains_content() {
        String line = DesktopNdjson.delta("你好").toLine();
        assertTrue(line.contains("\"type\":\"delta\""));
        assertTrue(line.contains("\"content\":\"你好\""));
    }

    @Test
    void done_line_contains_full_content() {
        String line = DesktopNdjson.done("完整回复").toLine();
        assertTrue(line.contains("\"type\":\"done\""));
        assertTrue(line.contains("\"content\":\"完整回复\""));
    }

    @Test
    void error_line_contains_message() {
        String line = DesktopNdjson.error("服务不可用").toLine();
        assertTrue(line.contains("\"type\":\"error\""));
        assertTrue(line.contains("\"message\":\"服务不可用\""));
    }

    @Test
    void image_line_contains_name_and_base64() {
        String line = DesktopNdjson.image("a.png", "AQI=").toLine();
        assertTrue(line.contains("\"type\":\"image\""));
        assertTrue(line.contains("\"message\":\"a.png\""));
        assertTrue(line.contains("\"content\":\"AQI=\""));
    }

    @Test
    void file_line_contains_name_and_base64() {
        String line = DesktopNdjson.file("b.txt", "CQgH").toLine();
        assertTrue(line.contains("\"type\":\"file\""));
        assertTrue(line.contains("\"message\":\"b.txt\""));
        assertTrue(line.contains("\"content\":\"CQgH\""));
    }

    @Test
    void escapes_special_characters() {
        String line = DesktopNdjson.delta("a\"b\\c").toLine();
        assertTrue(line.contains("a\\\"b\\\\c"));
    }
}
