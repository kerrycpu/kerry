package com.example.demo.controller;

import com.example.demo.desktop.BindSession;
import com.example.demo.desktop.BindStatusView;
import com.example.demo.desktop.DesktopBindService;
import com.example.demo.desktop.DesktopProfileMeView;
import com.example.demo.desktop.DesktopProfileService;
import com.example.demo.service.QrPngService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * 桌面微信扫码绑定 HTTP 接口：创建会话、轮询状态、H5 说明页、二维码 PNG 与 token 鉴权。
 */
@RestController
@RequestMapping("/api/desktop/bind")
public class DesktopBindController {

    private final DesktopBindService bindService;
    private final DesktopProfileService profileService;
    private final QrPngService qrPngService;

    /**
     * @param bindService    绑定服务
     * @param profileService 个人资料（扩展 /me）
     * @param qrPngService   二维码 PNG
     */
    public DesktopBindController(
            DesktopBindService bindService,
            DesktopProfileService profileService,
            QrPngService qrPngService) {
        this.bindService = bindService;
        this.profileService = profileService;
        this.qrPngService = qrPngService;
    }

    /**
     * 创建新的绑定会话，返回 ticket 与手机扫码 URL。
     *
     * @return 绑定会话 JSON
     */
    @PostMapping("/session")
    public BindSession createSession() {
        return bindService.createSession();
    }

    /**
     * 查询 ticket 当前绑定状态，供桌面轮询。
     *
     * @param ticket 绑定码
     * @return 状态视图 JSON
     */
    @GetMapping("/status")
    public BindStatusView status(@RequestParam String ticket) {
        return bindService.status(ticket);
    }

    /**
     * 手机端 H5 说明页：展示需在 ClawBot 发送的绑定口令。
     *
     * @param ticket 绑定码
     * @return HTML 页面
     */
    @GetMapping(value = "/page", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> bindPage(@RequestParam String ticket) {
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(buildBindPageHtml(ticket));
    }

    /**
     * 绑定口令二维码 PNG（内容为「绑定 &lt;ticket&gt;」文本，供微信扫后复制到 ClawBot）。
     *
     * <p>不编码局域网 HTTP 网页：微信扫码常无法打开 {@code 192.168.x.x} 链接。</p>
     *
     * @param ticket 绑定码
     * @return PNG 图片；ticket 无效或已过期时 404
     */
    @GetMapping(value = "/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> bindQr(@RequestParam String ticket) {
        Optional<String> command = bindService.bindCommand(ticket);
        if (command.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        byte[] png = qrPngService.toPng(command.get());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .contentType(MediaType.IMAGE_PNG)
                .body(png);
    }

    /**
     * 校验 desktopToken 并返回绑定摘要（含显示名与是否有自定义头像）。
     *
     * @param authorization {@code Authorization: Bearer <desktopToken>}
     * @return 绑定摘要；无有效 token 时 401
     */
    @GetMapping("/me")
    public ResponseEntity<DesktopProfileMeView> me(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> token = extractBearerToken(authorization);
        if (token.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return profileService.me(token.get())
                .<ResponseEntity<DesktopProfileMeView>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    /**
     * 吊销当前 desktopToken，退出绑定。
     *
     * @param authorization {@code Authorization: Bearer <desktopToken>}
     * @return 204；缺少 Bearer 时 401
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Optional<String> token = extractBearerToken(authorization);
        if (token.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        bindService.revoke(token.get());
        return ResponseEntity.noContent().build();
    }

    /**
     * 生成手机 H5 绑定说明页 HTML。
     *
     * @param ticket 绑定码
     * @return HTML 字符串
     */
    static String buildBindPageHtml(String ticket) {
        String safeTicket = ticket == null ? "" : ticket;
        String command = "绑定 " + safeTicket;
        return """
                <!DOCTYPE html>
                <html lang="zh-CN">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>桌面绑定</title>
                  <style>
                    body { font-family: sans-serif; margin: 0; padding: 24px 16px; background: #f5f5f5; color: #222; }
                    .card { max-width: 420px; margin: 0 auto; background: #fff; border-radius: 12px; padding: 24px; box-shadow: 0 2px 8px rgba(0,0,0,.08); }
                    h1 { font-size: 20px; margin: 0 0 12px; }
                    p { line-height: 1.6; margin: 0 0 16px; }
                    .cmd { font-size: 22px; font-weight: 700; text-align: center; padding: 16px; background: #eef6ff; border-radius: 8px; word-break: break-all; }
                    .hint { font-size: 14px; color: #666; margin-top: 16px; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <h1>绑定桌面客户端</h1>
                    <p>请打开微信 ClawBot，发送以下内容（勿改）：</p>
                    <div class="cmd">%s</div>
                    <p class="hint">发送成功后回到桌面客户端，稍候将自动登录。</p>
                  </div>
                </body>
                </html>
                """.formatted(command);
    }

    private static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }
}
