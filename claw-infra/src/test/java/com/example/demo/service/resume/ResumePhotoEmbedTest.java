package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumePhotoEmbed}：证件照裁成 3:4 JPEG data URI。
 */
class ResumePhotoEmbedTest {

    @Test
    void toJpegDataUri_cropsLandscapeToPortrait() throws Exception {
        byte[] jpeg = colorJpeg(120, 60, Color.RED);
        Optional<String> uri = ResumePhotoEmbed.toJpegDataUri(jpeg);
        assertTrue(uri.isPresent());
        assertTrue(uri.get().startsWith("data:image/jpeg;base64,"));
        byte[] decoded = Base64.getDecoder().decode(uri.get().substring("data:image/jpeg;base64,".length()));
        BufferedImage out = ImageIO.read(new java.io.ByteArrayInputStream(decoded));
        assertEquals(ResumePhotoEmbed.TARGET_WIDTH, out.getWidth());
        assertEquals(ResumePhotoEmbed.TARGET_HEIGHT, out.getHeight());
    }

    @Test
    void toJpegDataUri_emptyIsEmpty() {
        assertTrue(ResumePhotoEmbed.toJpegDataUri(null).isEmpty());
        assertTrue(ResumePhotoEmbed.toJpegDataUri(new byte[0]).isEmpty());
        assertTrue(ResumePhotoEmbed.toJpegDataUri(new byte[]{1, 2, 3}).isEmpty());
    }

    static byte[] colorJpeg(int width, int height, Color color) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", out);
        return out.toByteArray();
    }
}
