package com.example.demo.agent.handler.impl;

import com.example.demo.agent.AgentContext;
import com.example.demo.agent.handler.MessageHandler;
import com.example.demo.agent.llm.ImageRouter;
import com.example.demo.agent.llm.LlmService;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.agent.memory.ContextMemory.PendingImage;
import com.example.demo.agent.ocr.OcrService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.*;

/**
 * LLM 消息处理器——处理图文消息的核心入口。
 *
 * 职责：图片消息的 OCR 暂存 + 超时等待 + 用户追问时的图文合并。
 * 不负责具体的 LLM 调用（交给 LlmService）和路由判断（交给 ImageRouter）。
 *
 * 整条链路：
 *   AgentDispatcher.dispatch() → handle(ctx) → 看是否有图片
 *     ├─ 有图 → onImage()   → OCR + 暂存 + 启动 30 秒超时
 *     ├─ 无图 → onText()    → 查暂存
 *     │   ├─ 有暂存 → onMergedWithImage() → 图文合并 → ImageRouter 路由
 *     │   └─ 无暂存 → 纯文字 LLM
 *     └─ 超时 → onTimeout() → 抢 pending，抢到就视觉模型描述图片
 *
 * 并发安全：onText 和 onTimeout 通过 takePendingImage()（原子操作）互斥，
 * 同一时刻只有一条路径能拿到 pending，另一条拿 null 自动跳过。
 */
@Order(10)
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmHandler implements MessageHandler {

    /** 等待用户发文字的超时秒数，超时后走视觉模型自动描述图片 */
    private static final int WAIT_SECONDS = 30;

    private final LlmService llmService;
    private final ImageRouter imageRouter;
    private final OcrService ocrService;
    private final ContextMemory contextMemory;

    /** 单线程调度器，专门跑超时任务 */
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    /** userId → 超时任务句柄，onText 到达时用这个取消闹钟 */
    private final Map<String, ScheduledFuture<?>> timeouts = new ConcurrentHashMap<>();

    // ============================================================
    //  MessageHandler 接口
    // ============================================================

    /** 非空文本就接（包括 [图片消息] 占位符），图片消息也能走到这里 */
    @Override
    public boolean matches(String text) {
        return text != null && !text.isBlank();
    }

    /** 分岔口：看 ctx 里有没有图片数据 */
    @Override
    public void handle(AgentContext ctx) throws IOException {
        if (ctx.hasImage()) {
            onImage(ctx);   // 路径 A：本消息携带图片
        } else {
            onText(ctx);    // 路径 C：本消息是纯文字
        }
    }

    // ============================================================
    //  路径 A：收到图片
    //  步骤：OCR → 暂存 → 启动超时 → 回复用户等待
    // ============================================================

    private void onImage(AgentContext ctx) throws IOException {
        String userId = ctx.getFromUserId();
        int imageKb = ctx.getImageBytes().length / 1024;
        log.info("┌─ [图片到达] user={} | 图片大小={}KB", userId, imageKb);

        // ① OCR 提取文字（静默，不展示给用户）
        String ocrText = ocrService.recognize(ctx.getImageBytes());
        log.info("├─ [OCR完成] 识别{}字 | 内容: {}", ocrText.length(),
                ocrText.length() > 0
                        ? ocrText.substring(0, Math.min(50, ocrText.length())).replace("\n", " ")
                        : "(无)");

        // ② 暂存：图片 bytes + OCR 文字 + 回复用的 client 全打包存进 ContextMemory
        contextMemory.savePendingImage(userId, ctx.getImageBytes(), ocrText, ctx.getClient());

        // ③ 启动 30 秒超时任务（闹钟）
        ILinkClient client = ctx.getClient();
        ScheduledFuture<?> timeout = scheduler.schedule(
                () -> onTimeout(userId, client),   // 超时后执行
                WAIT_SECONDS, TimeUnit.SECONDS);
        timeouts.put(userId, timeout);             // 记下来，文字来了好取消

        log.info("├─ [超时任务] 已启动，{}秒后若未收到文字则走视觉模型", WAIT_SECONDS);

        // ④ 立即回复——OCR 文字不暴露，只说"图收到了"
        ctx.reply("已收到图片，" + WAIT_SECONDS + " 秒内发送文字可追问，超时将自动分析");
        log.info("└─ [已回复] 告知用户等待文字");
    }

    // ============================================================
    //  路径 B：超时（30 秒后自动触发）
    //  和 onText 竞争 pending——谁先取到谁处理，另一个拿 null 跳过
    // ============================================================

    private void onTimeout(String userId, ILinkClient client) {
        log.info("┌─ [超时触发] user={}", userId);
        timeouts.remove(userId); // 清理闹钟记录

        // ★ 关键：和 onText() 竞争同一个 pending
        // takePendingImage() 底层是 ConcurrentHashMap.remove()，原子操作
        // 文字先到 → pending 被 onText 取走 → 这里拿 null → 跳过
        // 超时先到 → 这里拿到 pending → onText 拿 null → 纯文字降级
        PendingImage pending = contextMemory.takePendingImage(userId);
        if (pending == null) {
            log.info("├─ [竞态] pending已被文字路径取走 → 跳过视觉模型");
            log.info("└─ [结束]");
            return;
        }

        // 用户确实没发文字 → 视觉模型一次性理解图片
        log.info("├─ [竞态] pending仍存在 → 用户未发文字 → 走视觉模型");
        try {
            String visualReply = llmService.chat(userId,
                    "请描述这张图片的内容，包括：文字信息、主要物体、场景、颜色、布局等。请尽量详细。",
                    pending.imageBytes());  // ← 传图给视觉模型
            client.sendText(userId, visualReply);
            log.info("└─ [视觉模型完成] 回复长度={}", visualReply.length());
        } catch (IOException e) {
            log.error("└─ [失败] 超时视觉回复异常: {}", e.getMessage());
        }
    }

    // ============================================================
    //  路径 C：收到文字
    //  先取消闹钟，再抢 pending——抢到了就是图文合并，没抢到就是纯文字
    // ============================================================

    private void onText(AgentContext ctx) throws IOException {
        String userId = ctx.getFromUserId();
        log.info("┌─ [文字到达] user={} | 内容: {}", userId,
                ctx.getContent().length() > 50
                        ? ctx.getContent().substring(0, 50) + "..."
                        : ctx.getContent());

        // ① 取消超时闹钟（如果还没触发的话）
        ScheduledFuture<?> timeout = timeouts.remove(userId);
        if (timeout != null) {
            timeout.cancel(false);   // false = 不打断正在执行的任务（如果已触发则无效）
            log.info("├─ [取消超时] 已取消");
        }

        // ② 竞争 pending——和 onTimeout() 谁先到谁拿到
        PendingImage pending = contextMemory.takePendingImage(userId);

        if (pending != null) {
            // 抢到了 → 图文合并
            log.info("├─ [找到暂存] 图片{}KB | OCR{}字 → 进入图文合并",
                    pending.imageBytes() != null ? pending.imageBytes().length / 1024 : 0,
                    pending.ocrText().length());
            onMergedWithImage(ctx, pending);
        } else {
            // 没抢到（pending 被超时取走，或本来就没有）→ 纯文字流程
            log.info("├─ [无暂存] → 纯文字 LLM");
            String reply = llmService.chat(userId, ctx.getContent(), null);
            ctx.reply(reply);
            log.info("└─ [纯文字完成] 回复长度={}", reply.length());
        }
    }

    // ============================================================
    //  路径 D：图文合并
    //  OCR 文字 + 用户问题拼成完整 prompt，再判断走纯文字还是多模态
    // ============================================================

    private void onMergedWithImage(AgentContext ctx, PendingImage pending) throws IOException {
        byte[] imageBytes = pending.imageBytes();   // 图片原始数据
        String ocrText = pending.ocrText();         // 之前 OCR 提取的文字
        String userMessage = ctx.getContent();       // 用户刚发的文字

        // 拼接完整 prompt：OCR 文字 + 用户问题
        String fullPrompt = buildFullPrompt(ocrText, userMessage);
        log.info("├─ [合成提示词] {}字 | OCR{}字 | 图片{}KB",
                fullPrompt.length(), ocrText.length(),
                imageBytes != null ? imageBytes.length / 1024 : 0);

        String reply;
        if (imageBytes == null || imageBytes.length == 0) {
            // 图片丢了（异常情况）→ 降级纯文字
            log.info("├─ [降级] 图片数据为空 → 纯文字 LLM");
            reply = llmService.chat(ctx.getFromUserId(), fullPrompt, null);

        } else if (ocrText.isBlank()) {
            // 图片里没字（风景照、人脸、Logo）→ 直接多模态，不路由
            log.info("├─ [多模态] 图中无文字 → 直接传图");
            reply = llmService.chat(ctx.getFromUserId(), fullPrompt, imageBytes);

        } else {
            // 图片里有字 → 走路由：LLM 先看纯文字能不能答，不能才传图
            log.info("├─ [路由] 图中有文字 → LLM 判断是否需要看图");
            reply = imageRouter.handle(ctx.getFromUserId(), fullPrompt, imageBytes);
        }

        ctx.reply(reply);
        log.info("└─ [图文合并完成] 回复长度={}", reply.length());
    }

    /** 拼接给 LLM 的完整上下文 */
    private String buildFullPrompt(String ocrText, String userMessage) {
        StringBuilder sb = new StringBuilder("用户发了一张图片");
        if (!ocrText.isBlank()) {
            sb.append("，OCR 识别文字：\n").append(ocrText);
        }
        sb.append("\n\n用户问：").append(userMessage);
        return sb.toString();
    }

}
