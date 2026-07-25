package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.agent.tool.support.OutboundImageSupport;
import com.example.demo.agent.tool.support.OutboundReplySupport;
import com.example.demo.service.reply.ReplyService;
import com.example.demo.service.search.ImageBytesOutcome;
import com.example.demo.service.search.SearchService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 图片搜索 Tool：异步搜索互联网图片并发送到微信。
 */
@Slf4j
@Component
public class ImageSearchTool implements Tool {

    private static final int MAX_RESULTS = 3;

    private final SearchService searchService;
    private final ContextMemory contextMemory;
    private final ReplyService replyService;
    private final Executor imageOutboundExecutor;

    /**
     * @param searchService         搜索服务
     * @param contextMemory         会话内存
     * @param replyService          回复服务
     * @param imageOutboundExecutor 图片下载/发送专用线程池
     */
    public ImageSearchTool(
            SearchService searchService,
            ContextMemory contextMemory,
            ReplyService replyService,
            @Qualifier("imageGenTaskExecutor") Executor imageOutboundExecutor) {
        this.searchService = searchService;
        this.contextMemory = contextMemory;
        this.replyService = replyService;
        this.imageOutboundExecutor = imageOutboundExecutor;
    }

    @Override
    public String name() {
        return "image_search";
    }

    @Override
    public String description() {
        return "搜索互联网上的真实图片。用户要看照片、找图、搜索图片时调用。"
                + "输入搜索关键词（英文更佳）";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
            "type", "object",
            "properties", Map.of(
                "query", Map.of("type", "string", "description", "图片搜索关键词")
            ),
            "required", List.of("query")
        );
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    /**
     * 异步搜索并下载图片，完成后自动发送。
     *
     * @param userId 当前用户 ID
     * @param input  JSON 或纯文本关键词
     * @return 任务提交确认文案
     */
    @Override
    public String execute(String userId, String input) {
        String query = ToolJson.field(input, "query");
        if (query.isBlank()) {
            return ImageBytesOutcome.failure("请输入图片搜索关键词").errorMessage();
        }

        if (userId == null || userId.isBlank()) {
            return completeSynchronously(query, null, null);
        }

        ILinkClient client = contextMemory.getReplyClient(userId);
        contextMemory.markOutboundInFlight(userId);
        imageOutboundExecutor.execute(() -> deliverAsync(userId, query, client));
        return "已提交图片搜索，完成后将自动发送（约需数秒）";
    }

    private void deliverAsync(String userId, String query, ILinkClient client) {
        try {
            ImageBytesOutcome outcome = searchService.searchAndDownloadImages(query, MAX_RESULTS);
            if (!outcome.ok()) {
                OutboundImageSupport.notifyText(client, userId, outcome.errorMessage());
                return;
            }
            if (outcome.imageBytes().isEmpty()) {
                OutboundImageSupport.notifyText(client, userId,
                        "未找到与 \"" + query + "\" 相关的图片");
                return;
            }
            deliverImages(userId, client, outcome.imageBytes());
        } finally {
            OutboundReplySupport.finish(userId, client, contextMemory, replyService);
        }
    }

    private String completeSynchronously(String query, ILinkClient client, String userId) {
        ImageBytesOutcome outcome = searchService.searchAndDownloadImages(query, MAX_RESULTS);
        if (!outcome.ok()) {
            return outcome.errorMessage();
        }
        if (outcome.imageBytes().isEmpty()) {
            return "未找到与 \"" + query + "\" 相关的图片";
        }
        if (client != null && userId != null) {
            deliverImages(userId, client, outcome.imageBytes());
        }
        return "已找到 " + outcome.imageBytes().size() + " 张相关图片";
    }

    private void deliverImages(String userId, ILinkClient client, List<byte[]> images) {
        if (client != null) {
            OutboundImageSupport.sendImages(client, userId, images, "search", "异步搜图发送");
        } else {
            contextMemory.saveOutboundImages(userId, images);
            log.warn("搜图完成但无 reply client，已 fallback 暂存 userId={}", userId);
        }
    }
}
