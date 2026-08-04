package com.example.demo.service.speech.tts;

/**
 * MP3 音频工具：从字节流估算播放时长。
 *
 * <p>用于填充 {@link SynthesizedVoice#durationMs}，供 iLink 发送文件时使用。</p>
 */
public final class Mp3AudioUtils {

    private static final int[] BITRATES_KBPS = {
            0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0
    };

    private Mp3AudioUtils() {}

    /**
     * 根据 MP3 字节长度与帧头码率估算播放时长。
     *
     * @param mp3 MP3 文件二进制，可为 null
     * @return 估算毫秒数，至少为 1；null 或空数组返回 1
     */
    public static int estimateDurationMs(byte[] mp3) {
        if (mp3 == null || mp3.length == 0) {
            return 1;
        }

        int offset = skipId3Tag(mp3);
        int frameOffset = findFirstFrame(mp3, offset);
        if (frameOffset < 0) {
            return Math.max(1, mp3.length * 1000 / 4000);
        }

        int bitrateKbps = 64;
        if (frameOffset + 4 <= mp3.length) {
            int header = u8(mp3[frameOffset + 2]);
            int bitrateIndex = (header >> 4) & 0x0F;
            if (bitrateIndex > 0 && bitrateIndex < BITRATES_KBPS.length) {
                bitrateKbps = BITRATES_KBPS[bitrateIndex];
            }
        }

        if (bitrateKbps <= 0) {
            bitrateKbps = 64;
        }

        int durationMs = mp3.length * 8 * 1000 / (bitrateKbps * 1000);
        return Math.max(1, durationMs);
    }

    /** 跳过 ID3v2 标签头，返回音频帧起始偏移。 */
    private static int skipId3Tag(byte[] mp3) {
        if (mp3.length >= 10 && mp3[0] == 'I' && mp3[1] == 'D' && mp3[2] == '3') {
            int size = ((mp3[6] & 0x7F) << 21)
                    | ((mp3[7] & 0x7F) << 14)
                    | ((mp3[8] & 0x7F) << 7)
                    | (mp3[9] & 0x7F);
            return Math.min(mp3.length, 10 + size);
        }
        return 0;
    }

    /**
     * 查找第一个 MPEG 音频帧同步字位置。
     *
     * @param mp3   MP3 字节
     * @param start 搜索起始偏移
     * @return 帧起始索引，未找到返回 -1
     */
    private static int findFirstFrame(byte[] mp3, int start) {
        for (int i = start; i + 1 < mp3.length; i++) {
            if (u8(mp3[i]) == 0xFF && (u8(mp3[i + 1]) & 0xE0) == 0xE0) {
                return i;
            }
        }
        return -1;
    }

    /** 将 signed byte 转为 0–255 无符号值。 */
    private static int u8(byte value) {
        return value & 0xFF;
    }
}
