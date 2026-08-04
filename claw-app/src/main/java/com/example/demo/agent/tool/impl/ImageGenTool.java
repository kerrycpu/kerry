package com.example.demo.agent.tool.impl;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.tool.Tool;
import com.example.demo.agent.tool.ToolJson;
import com.example.demo.agent.tool.support.OutboundImageSupport;
import com.example.demo.agent.tool.support.OutboundReplySupport;
import com.example.demo.service.image.GenerationResult;
import com.example.demo.service.image.ImageGenerationService;
import com.example.demo.service.reply.ReplyService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * AI 生图 Tool：异步调用万相生成图片，完成后自动发送到微信。
 */
@Slf4j
@Component
public class ImageGenTool implements Tool {

    private final ImageGenerationService imageService;
    private final ContextMemory contextMemory;
    private final ReplyService replyService;
    private final Executor imageOutboundExecutor;

    public ImageGenTool(
            ImageGenerationService imageService,
            ContextMemory contextMemory,
            ReplyService replyService,
            @Qualifier("imageGenTaskExecutor") Executor imageOutboundExecutor) {
        this.imageService = imageService;
        this.contextMemory = contextMemory;
        this.replyService = replyService;
        this.imageOutboundExecutor = imageOutboundExecutor;
    }

    @Override
    public String name() {
        return "image_gen";
    }

    @Override
    public String description() {
        return "根据文字描述生成图片。用户要求画图、生成图片、创作图像时调用。"
                + "传入详细的图片描述（英文更佳）";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
            "type", "object",
            "properties", Map.of(
                "prompt", Map.of("type", "string",
                        "description", "图片描述，越详细越好")
            ),
            "required", List.of("prompt")
        );
    }

    @Override
    public String execute(String input) {
        return execute(null, input);
    }

    @Override
    public String execute(String userId, String input) {
        String prompt = ToolJson.field(input, "prompt");
        if (prompt.isBlank()) {
            return GenerationResult.failure("请输入图片描述").errorMessage();
        }

        if (userId == null || userId.isBlank()) {
            return completeSynchronously(prompt, null, null);
        }

        ILinkClient client = contextMemory.getReplyClient(userId);
        contextMemory.markOutboundInFlight(userId);
        imageOutboundExecutor.execute(() -> deliverAsync(userId, prompt, client));
        return "已提交图片生成任务，完成后将自动发送（约需 10–30 秒）";
    }

    private void deliverAsync(String userId, String prompt, ILinkClient client) {
        try {
            GenerationResult result = imageService.generate(prompt);
            if (!result.ok()) {
                OutboundImageSupport.notifyText(client, userId, result.errorMessage());
                return;
            }
            deliverImages(userId, client, result.imageBytes());
        } finally {
            OutboundReplySupport.finish(userId, client, contextMemory, replyService);
        }
    }

    private String completeSynchronously(String prompt, ILinkClient client, String userId) {
        GenerationResult result = imageService.generate(prompt);
        if (!result.ok()) {
            return result.errorMessage();
        }
        if (client != null && userId != null) {
            deliverImages(userId, client, result.imageBytes());
        }
        return "图片已生成，" + result.imageBytes().size() + " 张";
    }

    private void deliverImages(String userId, ILinkClient client, List<byte[]> images) {
        if (client != null) {
            OutboundImageSupport.sendImages(client, userId, images, "generated", "异步生图发送");
        } else {
            contextMemory.saveOutboundImages(userId, images);
            log.warn("生图完成但无 reply client，已 fallback 暂存 userId={}", userId);
        }
    }
}
