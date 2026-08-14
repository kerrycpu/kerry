package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeTtcFontExtractor} 从系统雅黑 Bold 抽出独立 TTF。
 */
class ResumeTtcFontExtractorTest {

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void extractFirstFace_fromMicrosoftYaHeiBold_isStandaloneTtf() throws Exception {
        Path ttc = Path.of("C:\\Windows\\Fonts\\msyhbd.ttc");
        assumeTrue(Files.isRegularFile(ttc), "本机无 msyhbd.ttc");

        byte[] ttf = ResumeTtcFontExtractor.extractFirstFace(ttc);

        assertTrue(ttf.length > 10_000);
        int magic = ((ttf[0] & 0xff) << 24)
                | ((ttf[1] & 0xff) << 16)
                | ((ttf[2] & 0xff) << 8)
                | (ttf[3] & 0xff);
        assertEquals(0x00010000, magic, "抽出结果应为 TrueType sfnt");
    }
}
