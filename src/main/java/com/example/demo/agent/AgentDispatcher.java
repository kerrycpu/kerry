package com.example.demo.agent;

import com.example.demo.agent.handler.MessageHandler;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Agent 调度中心——收到消息 → 找 handler → 处理 → 回复
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentDispatcher {

    private final List<MessageHandler> handlers;

    /**
     * 入口：SDK 收到消息后调这里
     */
    public void dispatch(WeixinMessage msg, ILinkClient client) throws IOException {
        // 调试：打印消息结构
        log.info("原始消息: msgType={}, items数量={}",
                msg.getMessage_type(),
                msg.getItem_list() != null ? msg.getItem_list().size() : 0);
        if (msg.getItem_list() != null) {
            for (int i = 0; i < msg.getItem_list().size(); i++) {
                MessageItem item = msg.getItem_list().get(i);
                log.info("  item[{}]: type={}, hasText={}, hasImage={}, hasFile={}, hasVoice={}, hasVideo={}",
                        i, item.getType(),
                        item.getText_item() != null,
                        item.getImage_item() != null,
                        item.getFile_item() != null,
                        item.getVoice_item() != null,
                        item.getVideo_item() != null);
            }
        }

        String text = extractText(msg);
        byte[] imageBytes = extractImage(msg, client);
        String fromUser = msg.getFrom_user_id();

        // 文字和图片都没有才跳过
        if ((text == null || text.isBlank()) && imageBytes == null) {
            log.info("空消息，跳过。发送人: {}", fromUser);
            return;
        }

        // 纯图片消息给一个占位文本，让 handler 能匹配
        String displayText = (text != null && !text.isBlank()) ? text : "[图片消息]";

        log.info("收到消息: [{}] {}，有图片: {}", fromUser, displayText, imageBytes != null);

        AgentContext ctx = new AgentContext(fromUser, displayText, client, imageBytes);

        for (MessageHandler handler : handlers) {
            if (handler.matches(displayText)) {
                try {
                    handler.handle(ctx);
                } catch (Exception e) {
                    log.error("handler 处理失败: {}", e.getMessage(), e);
                    ctx.reply("处理失败，请稍后重试");
                }
                return;
            }
        }
    }

    /** 提取第一条文本内容 */
    private String extractText(WeixinMessage msg) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;

        for (MessageItem item : items) {
            if (item.getText_item() != null) {
                return item.getText_item().getText();
            }
        }
        return null;
    }

    /** 从消息中下载第一个图片 */
    private byte[] extractImage(WeixinMessage msg, ILinkClient client) {
        List<MessageItem> items = msg.getItem_list();
        if (items == null) return null;

        for (MessageItem item : items) {
            if (item.getImage_item() != null) {
                try {
                    log.info("下载图片...");
                    return client.downloadImageFromMessageItem(item);
                } catch (Exception e) {
                    log.error("下载图片失败: {}", e.getMessage());
                    return null;
                }
            }
        }
        return null;
    }

}
