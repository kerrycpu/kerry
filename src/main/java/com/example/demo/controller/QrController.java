package com.example.demo.controller;

import com.example.demo.ilink.IlinkService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * iLink 登录二维码的 Web 展示控制器。
 *
 * <p>提供 {@code /qr} 页面，将 {@link IlinkService} 中的二维码内容渲染为可扫码图片。</p>
 */
@Controller
@RequiredArgsConstructor
public class QrController {

    private final IlinkService ilinkService;

    /**
     * 返回 iLink 登录二维码的 HTML 页面。
     *
     * <p>若二维码尚未生成，则提示用户先执行 CLI {@code testilink} 命令。</p>
     *
     * @return HTML 页面字符串
     */
    @GetMapping("/qr")
    @ResponseBody
    /** HTTP GET /qr → 此方法：从 IlinkService 取二维码内容 → 渲染 HTML 页面 */
    public String qr() {
        if (ilinkService.isLoggedIn()) {
            return """
                    <html><body style="text-align:center;padding-top:50px;font-family:sans-serif">
                    <h2>已登录</h2>
                    <p>会话在 24 小时内有效，重启服务无需重新扫码。</p>
                    </body></html>""";
        }

        String content = ilinkService.getQrCodeContent();
        if (content == null || content.isBlank()) {
            return """
                    <html><body style="text-align:center;padding-top:50px;font-family:sans-serif">
                    <h2>尚未生成二维码</h2>
                    <p>请等待服务初始化，或在 CLI 中执行 <code>testilink</code> 命令</p>
                    </body></html>""";
        }

        String encoded = URLEncoder.encode(content, StandardCharsets.UTF_8);
        return """
                <html><head>
                <meta charset="UTF-8">
                <style>
                    body { text-align:center; padding-top:30px; font-family:sans-serif; }
                    img { border:2px solid #ddd; border-radius:8px; padding:10px; }
                </style>
                </head><body>
                <h2>扫描二维码登录</h2>
                <img src="https://api.qrserver.com/v1/create-qr-code/?size=300x300&data=%s" alt="QR Code">
                </body></html>
                """.formatted(encoded);
    }

}
