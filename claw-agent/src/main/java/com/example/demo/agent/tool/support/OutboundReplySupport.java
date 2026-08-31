package com.example.demo.agent.tool.support;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.pending.DeferredReply;
import com.example.demo.service.reply.ReplyService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.List;

/**
 * 异步图片 outbound 完成后发送延迟文字回复。
 *
 * <p>生图/搜图先直发图片，再通过 {@link ReplyService} 补发 LLM 文字说明。</p>
 */
@Slf4j
public final class OutboundReplySupport {

    private OutboundReplySupport() {}

    /**
     * 图片 outbound 结束：发送延迟文字并清除 in-flight 标记。
     *
     * @param userId         用户 ID
     * @param client         本轮捕获的 iLink 客户端
     * @param contextMemory  会话内存
     * @param replyService   回复服务
     */
    public static void finish(String userId, ILinkClient client,
                              ContextMemory contextMemory, ReplyService replyService) {
        List<DeferredReply> deferredReplies = contextMemory.completeOutboundAndTakeDeferredReplies(userId);
        if (client == null) {
            return;
        }
        for (DeferredReply deferred : deferredReplies) {
            try {
                    replyService.replyPreferringVoice(
                            userId, client, deferred.text(),
                            deferred.preferVoice(), deferred.voiceOverride());
                    log.info("├─ [延迟文字回复] {} 字", deferred.text().length());
            } catch (IOException e) {
                log.error("延迟文字回复失败: {}", e.getMessage());
            }
        }
    }
}
