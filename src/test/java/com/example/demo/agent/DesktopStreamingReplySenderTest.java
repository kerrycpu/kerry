package com.example.demo.agent;

import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

class DesktopStreamingReplySenderTest {

    @Test
    void sendText_emitsDeltasAndDone() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendText("u1", "你好世界ABCDEF");
        sender.finish();
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"delta\""));
        assertTrue(out.contains("\"type\":\"done\""));
        assertTrue(out.contains("你好世界ABCDEF"));
    }

    @Test
    void sendImage_emitsStatusOnly() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendImage("u1", new byte[]{1, 2}, "a.png", "图");
        sender.finish();
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"status\""));
        assertFalse(out.contains("\"type\":\"delta\""));
    }
}
