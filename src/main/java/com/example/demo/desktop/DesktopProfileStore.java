package com.example.demo.desktop;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 桌面个人资料落盘：profiles.json + avatars 目录。
 *
 * <p>按 {@code wechatUserId} 索引；线程安全读写。</p>
 */
class DesktopProfileStore {

    private static final Logger log = LoggerFactory.getLogger(DesktopProfileStore.class);
    private static final TypeReference<Map<String, DesktopProfileEntry>> MAP_TYPE =
            new TypeReference<>() {};

    private final Path rootDir;
    private final Path profilesFile;
    private final Path avatarsDir;
    private final ObjectMapper objectMapper;
    private final Map<String, DesktopProfileEntry> cache = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    /**
     * @param rootDir 根目录，如 {@code data/desktop-profiles}
     */
    DesktopProfileStore(Path rootDir) {
        this(rootDir, new ObjectMapper());
    }

    DesktopProfileStore(Path rootDir, ObjectMapper objectMapper) {
        this.rootDir = rootDir;
        this.profilesFile = rootDir.resolve("profiles.json");
        this.avatarsDir = rootDir.resolve("avatars");
        this.objectMapper = objectMapper;
        loadFromDisk();
    }

    /**
     * 查询用户资料。
     *
     * @param wechatUserId 微信用户 ID
     * @return 资料；无记录时 empty
     */
    Optional<DesktopProfileEntry> get(String wechatUserId) {
        if (wechatUserId == null || wechatUserId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(cache.get(wechatUserId));
    }

    /**
     * 保存或覆盖用户资料元数据。
     *
     * @param wechatUserId 微信用户 ID
     * @param entry        资料记录
     */
    void put(String wechatUserId, DesktopProfileEntry entry) {
        if (wechatUserId == null || wechatUserId.isBlank() || entry == null) {
            return;
        }
        synchronized (lock) {
            cache.put(wechatUserId, entry);
            persistLocked();
        }
    }

    /**
     * 读取头像文件字节。
     *
     * @param fileName 相对 avatars 的文件名
     * @return 文件内容；不存在时 empty
     */
    Optional<byte[]> readAvatarBytes(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.contains("..") || fileName.contains("/")
                || fileName.contains("\\")) {
            return Optional.empty();
        }
        Path path = avatarsDir.resolve(fileName).normalize();
        if (!path.startsWith(avatarsDir.normalize())) {
            return Optional.empty();
        }
        try {
            if (!Files.isRegularFile(path)) {
                return Optional.empty();
            }
            return Optional.of(Files.readAllBytes(path));
        } catch (IOException e) {
            log.warn("读取头像失败: {}", fileName, e);
            return Optional.empty();
        }
    }

    /**
     * 写入头像文件。
     *
     * @param fileName 文件名
     * @param bytes    内容
     * @throws IOException 写盘失败
     */
    void writeAvatarBytes(String fileName, byte[] bytes) throws IOException {
        ensureDirs();
        Path path = avatarsDir.resolve(fileName).normalize();
        if (!path.startsWith(avatarsDir.normalize())) {
            throw new IOException("非法头像路径");
        }
        Files.write(path, bytes);
    }

    /**
     * 删除头像文件（忽略不存在）。
     *
     * @param fileName 文件名
     */
    void deleteAvatarFile(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return;
        }
        Path path = avatarsDir.resolve(fileName).normalize();
        if (!path.startsWith(avatarsDir.normalize())) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("删除头像失败: {}", fileName, e);
        }
    }

    private void loadFromDisk() {
        if (!Files.isRegularFile(profilesFile)) {
            return;
        }
        try {
            Map<String, DesktopProfileEntry> loaded =
                    objectMapper.readValue(profilesFile.toFile(), MAP_TYPE);
            if (loaded != null) {
                cache.putAll(loaded);
            }
        } catch (IOException e) {
            log.warn("加载桌面资料失败: {}", profilesFile, e);
        }
    }

    private void persistLocked() {
        try {
            ensureDirs();
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(profilesFile.toFile(), new HashMap<>(cache));
        } catch (IOException e) {
            log.warn("持久化桌面资料失败: {}", profilesFile, e);
        }
    }

    private void ensureDirs() throws IOException {
        Files.createDirectories(rootDir);
        Files.createDirectories(avatarsDir);
    }
}
