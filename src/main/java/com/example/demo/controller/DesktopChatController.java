package com.example.demo.controller;

import com.example.demo.desktop.DesktopChatRequest;
import com.example.demo.desktop.DesktopChatService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 桌面端 HTTP 接口。
 */
@RestController
@RequestMapping("/api/desktop")
public class DesktopChatController {

    private final DesktopChatService desktopChatService;

    public DesktopChatController(DesktopChatService desktopChatService) {
        this.desktopChatService = desktopChatService;
    }

    /**
     * 流式文字聊天（NDJSON）。
     *
     * @param request 会话 ID 与用户消息
     * @return 每行一个 JSON 事件
     */
    @PostMapping(value = "/chat/stream", produces = "application/x-ndjson")
    public ResponseEntity<StreamingResponseBody> stream(@RequestBody DesktopChatRequest request) {
        StreamingResponseBody body = out -> desktopChatService.streamChat(request, out);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .contentType(MediaType.parseMediaType("application/x-ndjson"))
                .body(body);
    }
}
