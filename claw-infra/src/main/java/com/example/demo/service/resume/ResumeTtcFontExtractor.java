package com.example.demo.service.resume;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 从 TrueType Collection（{@code .ttc}）抽出独立 TTF 字面。
 *
 * <p>openhtmltopdf / FontBox 的 {@code TTFParser} 会把整个 TTC 当单个 TTF 读，
 * 表偏移超出「单字体」长度后直接失败，粗体中文就会从 PDF 里消失。</p>
 */
final class ResumeTtcFontExtractor {

    private static final ConcurrentHashMap<String, byte[]> CACHE = new ConcurrentHashMap<>();

    private ResumeTtcFontExtractor() {
    }

    /**
     * 判断路径是否为字体集合文件。
     *
     * @param path 字体路径；可为 null
     * @return 扩展名为 {@code .ttc} 时 true
     */
    static boolean isTtc(Path path) {
        if (path == null) {
            return false;
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".ttc");
    }

    /**
     * 抽出集合中的第一个字面，结果按绝对路径缓存。
     *
     * @param ttcPath {@code .ttc} 文件
     * @return 可被 TTFParser 加载的 TTF 字节；失败时 null
     */
    static byte[] extractFirstFaceCached(Path ttcPath) {
        if (ttcPath == null || !Files.isRegularFile(ttcPath)) {
            return null;
        }
        String key = ttcPath.toAbsolutePath().normalize().toString();
        byte[] cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            byte[] extracted = extractFirstFace(ttcPath);
            byte[] existing = CACHE.putIfAbsent(key, extracted);
            return existing != null ? existing : extracted;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 将 TTC 中第 0 个字面改写成独立 TTF（重写表目录偏移）。
     *
     * @param ttcPath {@code .ttc} 文件
     * @return 独立 TTF 字节
     * @throws IOException 文件无法读取或不是合法 TTC
     */
    static byte[] extractFirstFace(Path ttcPath) throws IOException {
        byte[] ttc = Files.readAllBytes(ttcPath);
        if (ttc.length < 16 || !startsWith(ttc, "ttcf")) {
            throw new IOException("不是 TTC 文件: " + ttcPath);
        }
        int numFonts = readU32(ttc, 8);
        if (numFonts <= 0 || numFonts > 64) {
            throw new IOException("TTC 字面数量异常: " + numFonts);
        }
        int faceOffset = readU32(ttc, 12);
        if (faceOffset < 0 || faceOffset + 12 > ttc.length) {
            throw new IOException("TTC 字面偏移越界");
        }
        int numTables = readU16(ttc, faceOffset + 4);
        if (numTables <= 0 || numTables > 64) {
            throw new IOException("TTF 表数量异常: " + numTables);
        }
        int dirStart = faceOffset + 12;
        int dirBytes = 16 * numTables;
        if (dirStart + dirBytes > ttc.length) {
            throw new IOException("TTF 表目录越界");
        }
        int[] tags = new int[numTables];
        int[] checksums = new int[numTables];
        int[] offsets = new int[numTables];
        int[] lengths = new int[numTables];
        for (int i = 0; i < numTables; i++) {
            int rec = dirStart + i * 16;
            tags[i] = readU32(ttc, rec);
            checksums[i] = readU32(ttc, rec + 4);
            offsets[i] = readU32(ttc, rec + 8);
            lengths[i] = readU32(ttc, rec + 12);
            if (offsets[i] < 0 || lengths[i] < 0
                    || (long) offsets[i] + lengths[i] > ttc.length) {
                throw new IOException("TTF 表数据越界: table=" + i);
            }
        }
        int headerSize = 12 + dirBytes;
        int[] newOffsets = new int[numTables];
        int cursor = headerSize;
        for (int i = 0; i < numTables; i++) {
            newOffsets[i] = cursor;
            cursor += (lengths[i] + 3) & ~3;
        }
        byte[] ttf = new byte[cursor];
        System.arraycopy(ttc, faceOffset, ttf, 0, 12);
        for (int i = 0; i < numTables; i++) {
            int rec = 12 + i * 16;
            writeU32(ttf, rec, tags[i]);
            writeU32(ttf, rec + 4, checksums[i]);
            writeU32(ttf, rec + 8, newOffsets[i]);
            writeU32(ttf, rec + 12, lengths[i]);
            System.arraycopy(ttc, offsets[i], ttf, newOffsets[i], lengths[i]);
        }
        return ttf;
    }

    private static boolean startsWith(byte[] data, String ascii) {
        if (data.length < ascii.length()) {
            return false;
        }
        for (int i = 0; i < ascii.length(); i++) {
            if (data[i] != (byte) ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int readU16(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 8) | (data[offset + 1] & 0xff);
    }

    private static int readU32(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 24)
                | ((data[offset + 1] & 0xff) << 16)
                | ((data[offset + 2] & 0xff) << 8)
                | (data[offset + 3] & 0xff);
    }

    private static void writeU32(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }
}
