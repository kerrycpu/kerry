package com.example.demo.controller;

import com.example.demo.desktop.DesktopProfileMeView;
import com.example.demo.desktop.DesktopProfileService;
import com.example.demo.desktop.DesktopProfileUpdateRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

/**
 * 桌面个人资料 HTTP 接口：更新显示名/头像、拉取头像。
 */
@RestController
@RequestMapping("/api/desktop/profile")
public class DesktopProfileController {

    private final DesktopProfileService profileService;

    /**
     * @param profileService 资料服务
     */
    public DesktopProfileController(DesktopProfileService profileService) {
        this.profileService = profileService;
    }

    /**
     * 更新当前绑定用户的显示名与/或头像。
     *
     * <p>使用 POST（非 PUT）：桌面 CORS 对 PUT 预检会 403，前端表现为 Failed to fetch。</p>
     *
     * @param authorization Bearer desktopToken
     * @param request       更新内容
     * @return 更新后摘要；401 未授权；400 参数非法
     */
    @PostMapping
    public ResponseEntity<?> update(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) DesktopProfileUpdateRequest request) {
        Optional<String> token = extractBearerToken(authorization);
        if (token.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            Optional<DesktopProfileMeView> view = profileService.update(
                    token.get(),
                    request != null ? request : new DesktopProfileUpdateRequest(null, null, null));
            return view.<ResponseEntity<?>>map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() != null
                    ? e.getMessage() : "参数非法"));
        }
    }

    /**
     * 返回当前用户自定义头像字节。
     *
     * @param authorization Bearer desktopToken
     * @return JPEG；无头像或未授权时 404/401
     */
    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> token = extractBearerToken(authorization);
        if (token.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Optional<DesktopProfileService.AvatarPayload> avatar = profileService.readAvatar(token.get());
        if (avatar.isEmpty()) {
            // token 无效与无头像均 404，避免泄露 token 是否存在；前端用 hasAvatar 判断
            if (profileService.me(token.get()).isEmpty()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            }
            return ResponseEntity.notFound().build();
        }
        DesktopProfileService.AvatarPayload payload = avatar.get();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60")
                .body(payload.bytes());
    }

    private static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }
}
