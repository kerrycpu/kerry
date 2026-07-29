package com.example.demo.agent;

import com.example.demo.agent.extraction.MessageExtractor;
import com.example.demo.agent.extraction.MessageExtractor.ExtractedMessage;
import com.example.demo.agent.extraction.MessageExtractor.VoiceInfo;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.skill.SkillExecutor;
import com.example.demo.agent.trace.AgentTraceRecorder;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Agent 调度中心。
 *
 * Agent 调度入口：从 SDK 提取消息 → 生成 displayText → 组装 AgentContext → 遍历 Handler 责任链匹配执行。
 *
 * <ol>
 *   <li>调用 {@link MessageExtractor} 提取文字/图片/语音</li>
 *   <li>生成 displayText（供 Handler 匹配）</li>
 *   <li>组装 {@link AgentContext}</li>
 *   <li>遍历 {@link MessageHandler} 链，找到第一个命中者执行</li>
 * </ol>
 *
 * <p>Handler 按 {@code @Order} 升序排列，
 * 匹配后立即 {@code return}，不会继续遍历后续 Handler。</p>
 */
@Slf4j
@Component
public class AgentDispatcher {

    private final MessageExtractor messageExtractor;
    /** Spring 自动收集所有 MessageHandler 实现，按 {@code @Order} 排序 */
    private final List<MessageHandler> handlers;
    private final AgentTraceRecorder traceRecorder;
    private final SkillExecutor skillExecutor;

    public AgentDispatcher(MessageExtractor messageExtractor,
                           List<MessageHandler> handlers,
                           AgentTraceRecorder traceRecorder,
                           SkillExecutor skillExecutor) {
        this.messageExtractor = messageExtractor;
        this.handlers = handlers;
        this.traceRecorder = traceRecorder;
        this.skillExecutor = skillExecutor;
    }

    /**
     * SDK 消息入口。
     *
     * @param msg    SDK 封装的消息对象
     * @param client iLink 客户端（用于回复）
     * @throws IOException 提取或分发过程中 IO 失败时抛出
     */
    /** IlinkService → MessageProcessingService → 此方法：提取消息 → 责任链匹配 Handler → 执行 */
    public void dispatch(WeixinMessage msg, ILinkClient client) throws IOException {
        // 1. 提取消息内容
        ExtractedMessage extracted = messageExtractor.extract(msg, client);
        String text = extracted.text();
        byte[] imageBytes = extracted.imageBytes();
        VoiceInfo voiceInfo = extracted.voiceInfo();
        MessageExtractor.FileInfo fileInfo = extracted.fileInfo();

        // 2. 微信自带语音识别结果直接当文字，省 ASR 调用
        if (voiceInfo != null && voiceInfo.preRecognizedText() != null) {
            text = (text != null && !text.isBlank())
                    ? text + " " + voiceInfo.preRecognizedText()
                    : voiceInfo.preRecognizedText();
            voiceInfo = null;
        }

        // 3. 全部空则跳过
        byte[] voiceBytes = voiceInfo != null ? voiceInfo.bytes() : null;
        byte[] fileBytes = fileInfo != null ? fileInfo.bytes() : null;
        String fileName = fileInfo != null ? fileInfo.fileName() : null;
        if ((text == null || text.isBlank()) && imageBytes == null
                && voiceBytes == null && fileBytes == null) {
            log.info("空消息，跳过。发送人: {}", msg.getFrom_user_id());
            return;
        }

        // 4. 生成展示文本：有文字用文字，无文字用占位符让 Handler 能匹配
        String displayText;
        if (text != null && !text.isBlank()) {
            displayText = text;
        } else if (imageBytes != null) {
            displayText = "[图片消息]";
        } else if (voiceBytes != null) {
            displayText = "[语音消息]";
        } else {
            displayText = "[文件消息]";
        }

        // 5. 组装上下文
        int encodeType = voiceInfo != null ? voiceInfo.encodeType() : 0;
        int sampleRate = voiceInfo != null ? voiceInfo.sampleRate() : 8000;
        String messageType = resolveMessageType(text, imageBytes, voiceBytes, fileBytes);
        traceRecorder.begin(msg.getFrom_user_id(), displayText, messageType);

        AgentContext ctx = new AgentContext(msg.getFrom_user_id(), displayText, client,
                imageBytes, voiceBytes, encodeType, sampleRate, fileBytes, fileName, traceRecorder,
                PendingMessageCheck.get());

        // 6. Skill 工作流匹配（仅文字消息，≥5 字）
        if (text != null && text.length() >= 5 && imageBytes == null && fileBytes == null) {
            try {
                if (skillExecutor.tryHandle(ctx.getFromUserId(), text, client)) {
                    log.info("Skill 已接管 userId={}", ctx.getFromUserId());
                    traceRecorder.mark("skill");
                    traceRecorder.finish();
                    return;
                }
            } catch (Exception e) {
                log.error("Skill 匹配失败，回退正常流程: {}", e.getMessage());
            }
        }

        // 7. 责任链遍历：第一个 matches() 返回 true 的 Handler 执行后即停止
        try {
            for (MessageHandler handler : handlers) {
                if (handler.matches(displayText)) {
                    long started = System.nanoTime();
                    traceRecorder.setHandler(handler.getClass().getSimpleName());
                    try {
                        handler.handle(ctx);
                    } catch (Exception e) {
                        log.error("handler 处理失败: {}", e.getMessage(), e);
                        traceRecorder.fail(e.getMessage());
                        ctx.reply("处理失败，请稍后重试");
                    } finally {
                        log.info("LATENCY stage=handler handler={} handlerMs={}",
                                handler.getClass().getSimpleName(),
                                (System.nanoTime() - started) / 1_000_000);
                    }
                    return;
                }
            }
        } finally {
            traceRecorder.finish();
        }
    }

    private static String resolveMessageType(String text, byte[] imageBytes,
                                             byte[] voiceBytes, byte[] fileBytes) {
        boolean hasText = text != null && !text.isBlank()
                && !"[图片消息]".equals(text) && !"[语音消息]".equals(text) && !"[文件消息]".equals(text);
        boolean hasImage = imageBytes != null && imageBytes.length > 0;
        boolean hasVoice = voiceBytes != null && voiceBytes.length > 0;
        boolean hasFile = fileBytes != null && fileBytes.length > 0;
        int kinds = (hasText ? 1 : 0) + (hasImage ? 1 : 0) + (hasVoice ? 1 : 0) + (hasFile ? 1 : 0);
        if (kinds > 1) {
            return "mixed";
        }
        if (hasImage) {
            return "image";
        }
        if (hasVoice) {
            return "voice";
        }
        if (hasFile) {
            return "file";
        }
        return "text";
    }

}
