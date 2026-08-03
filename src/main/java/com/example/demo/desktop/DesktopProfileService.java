package com.example.demo.desktop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * 桌面个人资料：按微信用户读写显示名与头像。
 *
 * <p>鉴权依赖 {@link DesktopBindService#resolveToken}；退出绑定不删除资料。</p>
 */
@Service
public class DesktopProfileService {

    static final int DISPLAY_NAME_MAX = 32;
    static final int MAX_AVATAR_BYTES = 1024 * 1024;

    private final DesktopBindService bindService;
    private final DesktopProfileStore store;

    /**
     * Spring 构造：资料目录默认 {@code ${user.dir}/data/desktop-profiles}。
     *
     * @param bindService 绑定鉴权
     * @param rootDir     资料根目录
     */
    @Autowired
    public DesktopProfileService(
            DesktopBindService bindService,
            @Value("${desktop.profile.root-dir:${user.dir}/data/desktop-profiles}") String rootDir) {
        this(bindService, new DesktopProfileStore(Path.of(rootDir)));
    }

    /**
     * 测试或自定义 Store 注入。
     *
     * @param bindService 绑定鉴权
     * @param store       资料存储
     */
    DesktopProfileService(DesktopBindService bindService, DesktopProfileStore store) {
        this.bindService = bindService;
        this.store = store;
    }

    /**
     * 根据 desktopToken 组装当前用户摘要。
     *
     * @param desktopToken 长期凭证
     * @return 摘要；token 无效时 empty
     */
    public Optional<DesktopProfileMeView> me(String desktopToken) {
        Optional<String> userIdOpt = bindService.resolveToken(desktopToken);
        if (userIdOpt.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toMeView(userIdOpt.get()));
    }

    /**
     * 更新当前用户资料。
     *
     * @param desktopToken 长期凭证
     * @param request      更新内容
     * @return 更新后摘要；token 无效时 empty
     * @throws IllegalArgumentException 显示名或头像不合法
     */
    public Optional<DesktopProfileMeView> update(String desktopToken, DesktopProfileUpdateRequest request)
            throws IllegalArgumentException {
        Optional<String> userIdOpt = bindService.resolveToken(desktopToken);
        if (userIdOpt.isEmpty()) {
            return Optional.empty();
        }
        String wechatUserId = userIdOpt.get();
        DesktopProfileEntry current = store.get(wechatUserId)
                .orElse(new DesktopProfileEntry(null, null, 0L));

        String displayName = current.displayName();
        String avatarFileName = current.avatarFileName();

        if (request != null && request.displayName() != null) {
            displayName = normalizeDisplayName(request.displayName());
        }

        if (request != null && Boolean.TRUE.equals(request.clearAvatar())) {
            if (avatarFileName != null) {
                store.deleteAvatarFile(avatarFileName);
            }
            avatarFileName = null;
        } else if (request != null && request.avatarBase64() != null && !request.avatarBase64().isBlank()) {
            byte[] jpeg = decodeAndNormalizeAvatar(request.avatarBase64());
            String newName = UUID.randomUUID().toString().replace("-", "") + ".jpg";
            try {
                store.writeAvatarBytes(newName, jpeg);
            } catch (IOException e) {
                throw new IllegalArgumentException("头像保存失败", e);
            }
            if (avatarFileName != null) {
                store.deleteAvatarFile(avatarFileName);
            }
            avatarFileName = newName;
        }

        store.put(wechatUserId, new DesktopProfileEntry(
                displayName,
                avatarFileName,
                System.currentTimeMillis()));
        return Optional.of(toMeView(wechatUserId));
    }

    /**
     * 读取当前用户头像字节。
     *
     * @param desktopToken 长期凭证
     * @return 头像内容与 Content-Type；无头像或无效 token 时 empty
     */
    public Optional<AvatarPayload> readAvatar(String desktopToken) {
        Optional<String> userIdOpt = bindService.resolveToken(desktopToken);
        if (userIdOpt.isEmpty()) {
            return Optional.empty();
        }
        Optional<DesktopProfileEntry> entry = store.get(userIdOpt.get());
        if (entry.isEmpty() || entry.get().avatarFileName() == null
                || entry.get().avatarFileName().isBlank()) {
            return Optional.empty();
        }
        return store.readAvatarBytes(entry.get().avatarFileName())
                .map(bytes -> new AvatarPayload(bytes, MediaType.IMAGE_JPEG_VALUE));
    }

    /**
     * 头像响应载荷。
     *
     * @param bytes       图片字节
     * @param contentType MIME 类型
     */
    public record AvatarPayload(byte[] bytes, String contentType) {
    }

    private DesktopProfileMeView toMeView(String wechatUserId) {
        String masked = DesktopBindService.maskWechatUserId(wechatUserId);
        Optional<DesktopProfileEntry> entry = store.get(wechatUserId);
        String customName = entry.map(DesktopProfileEntry::displayName).orElse(null);
        String displayName = (customName != null && !customName.isBlank()) ? customName : masked;
        boolean hasAvatar = entry.isPresent()
                && entry.get().avatarFileName() != null
                && !entry.get().avatarFileName().isBlank();
        return new DesktopProfileMeView(masked, displayName, hasAvatar);
    }

    /**
     * 校验并规范化显示名。
     *
     * @param raw 原始输入
     * @return trim 后名称
     */
    static String normalizeDisplayName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("显示名不能为空");
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("显示名不能为空");
        }
        if (trimmed.length() > DISPLAY_NAME_MAX) {
            throw new IllegalArgumentException("显示名最多 " + DISPLAY_NAME_MAX + " 个字符");
        }
        return trimmed;
    }

    /**
     * 解码 base64 头像并规范为 JPEG。
     *
     * @param avatarBase64 可含 data URL 前缀
     * @return JPEG 字节
     */
    static byte[] decodeAndNormalizeAvatar(String avatarBase64) {
        String payload = avatarBase64.trim();
        int comma = payload.indexOf(',');
        if (payload.toLowerCase(Locale.ROOT).startsWith("data:") && comma > 0) {
            payload = payload.substring(comma + 1);
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(payload);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("头像不是合法 base64", e);
        }
        if (raw.length == 0) {
            throw new IllegalArgumentException("头像为空");
        }
        if (raw.length > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("头像过大（上限约 1MB）");
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(raw));
            if (image == null) {
                throw new IllegalArgumentException("无法识别的图片格式（请用 jpeg/png/webp）");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "jpg", out)) {
                throw new IllegalArgumentException("头像转 JPEG 失败");
            }
            byte[] jpeg = out.toByteArray();
            if (jpeg.length > MAX_AVATAR_BYTES) {
                throw new IllegalArgumentException("头像过大（上限约 1MB）");
            }
            return jpeg;
        } catch (IOException e) {
            throw new IllegalArgumentException("头像解码失败", e);
        }
    }
}
