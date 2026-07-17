package com.example.demo.agent.llm;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 图片路由器——决定是否需要把图片传给 LLM，省多模态 token。
 *
 * 策略：两轮试探
 *   第 1 轮：只发文字（userMessage 里已含 OCR 文字 + 用户问题），不传图
 *     ├─ LLM 能答 → 直接返回结果（图片 0 次传输）
 *     └─ LLM 判断需要看图 → 返回 "NEED_IMAGE"
 *   第 2 轮：传图 + 文字，LLM 看图后回答（图片 1 次传输）
 *
 * 适用场景：
 *   - 收据、文档、聊天截图 → OCR 文字够用 → 不传图 ✓
 *   - 设计图、风景照、人脸 → OCR 不够 → 第 2 轮传图
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageRouter {

    private final LlmService llmService;

    /**
     * @param userId      用户 ID
     * @param userMessage 已拼好的完整提示词（含 OCR 文字 + 用户问题）
     * @param imageBytes  图片原始数据（可能为 null，降级纯文字）
     * @return LLM 的最终回复
     */
    public String handle(String userId, String userMessage, byte[] imageBytes) {
        log.info("┌─ [路由开始] 提示词{}字 | 图片{}KB",
                userMessage.length(), imageBytes != null ? imageBytes.length / 1024 : 0);

        // 图片没了（异常）→ 降级纯文字
        if (imageBytes == null || imageBytes.length == 0) {
            log.info("├─ [降级] 图片为空 → 纯文字");
            log.info("└─ [路由结束]");
            return llmService.chat(userId, userMessage, null);
        }

        // ═══ 第 1 轮：纯文字试探（不传图） ═══
        log.info("├─ [第1轮] 纯文字试探（不传图）");
        String routingPrompt = """
                以下是一条图片消息的文本描述（含 OCR 文字及用户问题）：
                %s

                请判断：只根据以上文本信息能否回答？
                - 能 → 直接回答
                - 不能（需要看图片本身才能回答）→ 只回复 NEED_IMAGE，不要其他内容
                """.formatted(userMessage);
        String routingReply = llmService.chat(userId, routingPrompt, null);   // ← null = 不传图

        // ═══ 判断路由 ═══
        if ("NEED_IMAGE".equals(routingReply.trim())) {
            // 第 2 轮：LLM 需要看图 → 传图
            log.info("├─ [判断] LLM需要看图 → 第2轮传图");
            String reply = llmService.chat(userId, userMessage, imageBytes);  // ← 这次带上图
            log.info("└─ [路由结束] 多模态完成 | 回复{}字", reply.length());
            return reply;
        } else {
            // OCR 文字足够 → 直接用第 1 轮的结果，省了图片 token
            log.info("├─ [判断] OCR足够 → 不传图，省token");
            log.info("└─ [路由结束] 纯文本完成 | 回复{}字", routingReply.length());
            return routingReply;
        }
    }

}
