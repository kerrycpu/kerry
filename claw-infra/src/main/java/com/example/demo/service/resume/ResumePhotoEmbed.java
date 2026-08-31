package com.example.demo.service.resume;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Iterator;
import java.util.Optional;

/**
 * 将用户发来的证件照裁成 3:4 竖图并编成 JPEG data URI，供简历模板右上角嵌入。
 *
 * <p>解码失败或空字节时返回 empty，调用方省略头像块，不影响出 PDF。</p>
 */
public final class ResumePhotoEmbed {

    /** 嵌入用宽度（像素），约 26mm @ 96dpi 再略放大以保证清晰。 */
    static final int TARGET_WIDTH = 240;
    /** 嵌入用高度（像素），3:4 证件照比例。 */
    static final int TARGET_HEIGHT = 320;
    private static final float JPEG_QUALITY = 0.86f;

    private ResumePhotoEmbed() {
    }

    /**
     * 将任意图片规范为可嵌入 HTML 的 JPEG data URI。
     *
     * @param raw 用户上传的图片字节；可为 null
     * @return {@code data:image/jpeg;base64,...}；无法处理时 empty
     */
    public static Optional<String> toJpegDataUri(byte[] raw) {
        BufferedImage source = read(raw);
        if (source == null) {
            return Optional.empty();
        }
        BufferedImage portrait = cropToPortrait(source);
        BufferedImage scaled = scale(portrait, TARGET_WIDTH, TARGET_HEIGHT);
        byte[] jpeg = encodeJpeg(scaled);
        if (jpeg == null || jpeg.length == 0) {
            return Optional.empty();
        }
        return Optional.of("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg));
    }

    /**
     * 居中裁成 3:4，避免宽图把脸挤扁。
     *
     * @param source 原图
     * @return 3:4 裁切图
     */
    static BufferedImage cropToPortrait(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int cropWidth;
        int cropHeight;
        if (width * 4 >= height * 3) {
            cropHeight = height;
            cropWidth = Math.max(1, height * 3 / 4);
        } else {
            cropWidth = width;
            cropHeight = Math.max(1, width * 4 / 3);
        }
        int x = Math.max(0, (width - cropWidth) / 2);
        int y = Math.max(0, (height - cropHeight) / 2);
        return source.getSubimage(x, y, Math.min(cropWidth, width - x), Math.min(cropHeight, height - y));
    }

    private static BufferedImage read(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        try (ByteArrayInputStream in = new ByteArrayInputStream(raw)) {
            return ImageIO.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    private static BufferedImage scale(BufferedImage source, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] encodeJpeg(BufferedImage image) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            return null;
        }
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        if (param.canWriteCompressed()) {
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(image, null, null), param);
            writer.dispose();
            return out.toByteArray();
        } catch (Exception e) {
            writer.dispose();
            return null;
        }
    }
}
