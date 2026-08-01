package com.example.demo.service.drawio;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mermaid 在线渲染联调；默认跳过，加 {@code -Dmermaid.live=true} 启用。
 */
class MermaidRenderServiceLiveTest {

    @Test
    void liveRenderFlowchartPng() {
        Assumptions.assumeTrue(Boolean.getBoolean("mermaid.live"), "加 -Dmermaid.live=true 启用");

        MermaidRenderService service = new MermaidRenderService(
                "https://mermaid.ink", true,
                Duration.ofSeconds(10), Duration.ofSeconds(30));

        byte[] png = service.renderPng("""
                flowchart TD
                    A["用户"] --> B["登录"]
                """);

        assertNotNull(png);
        assertTrue(png.length > 100);
        // mermaid.ink 可能返回 PNG 或 JPEG
        boolean pngMagic = png[0] == (byte) 0x89 && png[1] == 'P';
        boolean jpegMagic = png[0] == (byte) 0xFF && png[1] == (byte) 0xD8;
        assertTrue(pngMagic || jpegMagic);
    }
}
