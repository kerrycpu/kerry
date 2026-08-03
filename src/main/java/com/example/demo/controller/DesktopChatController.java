package com.example.demo.controller;

import com.example.demo.desktop.DesktopChatRequest;
import com.example.demo.desktop.DesktopChatService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.Optional;

/**
 * 桌面端 HTTP 接口。
 */
@RestController
@RequestMapping("/api/desktop")
public class DesktopChatController {

    private final DesktopChatService desktopChatService;

    /**
     * 构造桌面聊天控制器。
     *
     * @param desktopChatService 聊天编排服务
     */
    public DesktopChatController(DesktopChatService desktopChatService) {
        this.desktopChatService = desktopChatService;
    }

    /**
     * 流式文字聊天（NDJSON）。
     *
     * <p>鉴权凭证优先取 body {@code desktopToken}；为空时合并
     * {@code Authorization: Bearer &lt;token&gt;}。</p>
     *
     * @param request       会话 ID 与用户消息
     * @param authorization 可选 Bearer 头
     * @param response      用于缩小缓冲，便于边写边推
     * @return 每行一个 JSON 事件
     */
    @PostMapping(value = "/chat/stream", produces = "application/x-ndjson")
    public ResponseEntity<StreamingResponseBody> stream(
            @RequestBody DesktopChatRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            HttpServletResponse response) {
        // 缩小 Servlet 缓冲，避免 NDJSON 在容器里攒一大包才发给前端
        response.setBufferSize(512);
        DesktopChatRequest effective = mergeDesktopToken(request, authorization);
        StreamingResponseBody body = out -> desktopChatService.streamChat(effective, out, response);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
                .header("X-Accel-Buffering", "no")
                .header(HttpHeaders.CONNECTION, "keep-alive")
                .contentType(MediaType.parseMediaType("application/x-ndjson"))
                .body(body);
    }

    /**
     * 将 Authorization Bearer 合并进请求（仅当 body 未带 desktopToken）。
     *
     * @param request       原始请求体；可为 null
     * @param authorization {@code Authorization} 头原文
     * @return 合并后的请求；request 为 null 时原样返回
     */
    static DesktopChatRequest mergeDesktopToken(DesktopChatRequest request, String authorization) {
        if (request == null) {
            return null;
        }
        return extractBearerToken(authorization)
                .map(request::withDesktopTokenIfAbsent)
                .orElse(request);
    }

    /**
     * 从 Authorization 头解析 Bearer token。
     *
     * @param authorization 请求头值
     * @return 非空 token；格式不对时 empty
     */
    static Optional<String> extractBearerToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = authorization.substring(7).trim();
        return token.isBlank() ? Optional.empty() : Optional.of(token);
    }
}
