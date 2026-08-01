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
    void escapes_special_characters() {
        String line = DesktopNdjson.delta("a\"b\\c").toLine();
        assertTrue(line.contains("a\\\"b\\\\c"));
    }
}
