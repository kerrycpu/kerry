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
 * desktopToken 与微信用户 ID 的映射。
 *
 * <p>落盘到 {@code tokens.json}，避免后端重启后桌面端仍持有本地 token 却全部 401。</p>
 */
class DesktopAuthStore {

    private static final Logger log = LoggerFactory.getLogger(DesktopAuthStore.class);
    private static final TypeReference<Map<String, String>> MAP_TYPE = new TypeReference<>() {};

    private final Path storeFile;
    private final ObjectMapper objectMapper;
    private final Map<String, String> tokenToUser = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    /**
     * 默认仅内存（测试用）。
     */
    DesktopAuthStore() {
        this(null, new ObjectMapper());
    }

    /**
     * @param storeFile 持久化文件；null 表示不落盘
     */
    DesktopAuthStore(Path storeFile) {
        this(storeFile, new ObjectMapper());
    }

    DesktopAuthStore(Path storeFile, ObjectMapper objectMapper) {
        this.storeFile = storeFile;
        this.objectMapper = objectMapper;
        loadFromDisk();
    }

    /**
     * 保存 token 与用户 ID 的绑定关系。
     *
     * @param desktopToken 长期凭证
     * @param wechatUserId iLink from_user_id
     */
    void put(String desktopToken, String wechatUserId) {
        if (desktopToken == null || desktopToken.isBlank() || wechatUserId == null || wechatUserId.isBlank()) {
            return;
        }
        synchronized (lock) {
            tokenToUser.put(desktopToken, wechatUserId);
            persistLocked();
        }
    }

    /**
     * 根据 token 解析微信用户 ID。
     *
     * @param desktopToken 长期凭证
     * @return 用户 ID；无效时 empty
     */
    Optional<String> resolve(String desktopToken) {
        if (desktopToken == null || desktopToken.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tokenToUser.get(desktopToken));
    }

    /**
     * 吊销 token，退出绑定时调用。
     *
     * @param desktopToken 长期凭证
     */
    void revoke(String desktopToken) {
        if (desktopToken == null || desktopToken.isBlank()) {
            return;
        }
        synchronized (lock) {
            tokenToUser.remove(desktopToken);
            persistLocked();
        }
    }

    private void loadFromDisk() {
        if (storeFile == null || !Files.isRegularFile(storeFile)) {
            return;
        }
        try {
            Map<String, String> loaded = objectMapper.readValue(storeFile.toFile(), MAP_TYPE);
            if (loaded != null) {
                tokenToUser.putAll(loaded);
                log.info("已加载桌面绑定 token {} 条", tokenToUser.size());
            }
        } catch (IOException e) {
            log.warn("加载桌面绑定 token 失败: {}", storeFile, e);
        }
    }

    private void persistLocked() {
        if (storeFile == null) {
            return;
        }
        try {
            Path parent = storeFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(storeFile.toFile(), new HashMap<>(tokenToUser));
        } catch (IOException e) {
            log.warn("持久化桌面绑定 token 失败: {}", storeFile, e);
        }
    }
}
