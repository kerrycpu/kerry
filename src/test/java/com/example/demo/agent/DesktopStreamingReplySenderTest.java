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
    void sendThinkingDelta_emitsThinkingEvent() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendThinkingDelta("u1", "先查天气");
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"thinking\""));
        assertTrue(out.contains("\"content\":\"先查天气\""));
    }

    @Test
    void sendTextDelta_liveStream_skipsDuplicateSendText() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendTextDelta("u1", "你");
        sender.sendTextDelta("u1", "好");
        assertTrue(sender.hasStreamedText());
        sender.sendText("u1", "你好");
        sender.finish();
        String out = sw.toString();
        assertEquals(2, out.split("\"type\":\"delta\"", -1).length - 1);
        assertTrue(out.contains("\"type\":\"done\""));
    }

    @Test
    void sendImage_emitsImageEventWithBase64() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendImage("u1", new byte[]{1, 2}, "a.png", "图");
        sender.finish();
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"image\""));
        assertTrue(out.contains("\"message\":\"a.png\""));
        assertTrue(out.contains("\"content\":\"AQI=\""));
        assertFalse(out.contains("\"type\":\"delta\""));
    }

    @Test
    void sendFile_emitsFileEventWithBase64() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendFile("u1", new byte[]{9, 8, 7}, "b.txt", "文件");
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"file\""));
        assertTrue(out.contains("\"message\":\"b.txt\""));
        assertTrue(out.contains("\"content\":\"CQgH\""));
    }

    @Test
    void sendImage_oversized_fallsBackToStatus() throws Exception {
        StringWriter sw = new StringWriter();
        var sender = new DesktopStreamingReplySender(sw::write, 8);
        sender.sendImage("u1", new byte[DesktopStreamingReplySender.MAX_ATTACHMENT_BYTES + 1], "big.png", "");
        String out = sw.toString();
        assertTrue(out.contains("\"type\":\"status\""));
        assertTrue(out.contains("image-too-large:big.png"));
        assertFalse(out.contains("\"type\":\"image\""));
    }
}
