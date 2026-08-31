package com.example.demo.agent.skill.resume;

import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.file.FileExtractionService;
import com.example.demo.service.file.FileNames;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.service.resume.ResumeContent;
import com.example.demo.service.resume.ResumeContentGuards;
import com.example.demo.service.resume.ResumeContentParser;
import com.example.demo.service.resume.ResumePdfRenderer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;

/**
 * 一页简历 Workflow 编排器：读入原文 → LLM 结构化精简 → 模板渲染 PDF → 外发。
 *
 * <p>有 pending 上传文件时默认抽文件；若本轮消息已是完整粘贴正文则改用粘贴内容。
 * PDF 文本层数字过少时将前两页光栅化走视觉抽取。要点尽量全部保留，靠缩小字号与行距收进一页。
 * 成功后直接 {@link ReplySender#sendFile} 下发真 PDF，并把结构化内容存为会话草稿，
 * 下一轮短修改（如「专业技能分段」）不必再发文件。用户发来的证件照会贴到右上角并随草稿记住。
 * 上传文件在本轮消费后清除。</p>
 */
@Slf4j
@Component
public class ResumeWorkflowExecutor {

    private static final String BOUNDARY_NOTE =
            "已按模板重排生成简历 PDF，不保证原版式（非原文件挤成一页）。";
    private static final String OVER_PAGE_WARN = "排版已尽量收紧，若仍显示两页请把 PDF 发回。";
    private static final String EXTRACT_FAIL_NOTE =
            "未能整理出有效简历（至少需要姓名）。请补充文字描述，或重新上传可选中文字的简历文件后重试。";
    private static final String REVISE_FAIL_NOTE =
            "未能根据这句修改生成新 PDF，上一版简历还在。请换一种说法再改，不必重新发文件。";
    private static final String DIGIT_STARVED_NOTE = "原件文字层缺少电话或日期数字，正在按页面识别…";
    /** 少于一个手机号的数字量，视为 PDF 文本层丢了 0-9。 */
    static final int MIN_SOURCE_DIGITS = 8;
    /** 文本层缺数字时最多光栅化的页数。 */
    static final int PREVIEW_PAGES = 2;

    private final ContextMemory contextMemory;
    private final FileExtractionService fileExtractionService;
    private final ResumeContentExtractor extractor;
    private final ResumePdfRenderer renderer;
    private final ImageFlowService imageFlowService;

    /**
     * @param contextMemory         会话上下文（pending 文件 / outbound / 头像）
     * @param fileExtractionService 上传文件文本抽取
     * @param extractor             LLM 结构化与精简
     * @param renderer              HTML 模板 → PDF
     * @param imageFlowService      本轮用户发来的图片
     */
    public ResumeWorkflowExecutor(
            ContextMemory contextMemory,
            FileExtractionService fileExtractionService,
            ResumeContentExtractor extractor,
            ResumePdfRenderer renderer,
            ImageFlowService imageFlowService) {
        this.contextMemory = contextMemory;
        this.fileExtractionService = fileExtractionService;
        this.extractor = extractor;
        this.renderer = renderer;
        this.imageFlowService = imageFlowService;
    }

    /**
     * 执行一页简历流程：抽取 → 精简 → 渲染 → 外发 PDF。
     *
     * @param userId      用户 ID
     * @param userMessage 用户本轮文字（指令或纯文字简历）
     * @param sender      回复通道
     * @throws IOException 发送失败
     */
    public void handle(String userId, String userMessage, ReplySender sender) throws IOException {
        ResumeIngest ingest = ingest(userId, userMessage, sender);
        if (ingest.alreadyEmitted()) {
            return;
        }
        Optional<ResumeContent> extracted = extractStage(ingest.rawText(), userMessage, ingest.pageImage());
        if (extracted.isEmpty()) {
            replyExtractFailure(userId, sender, ingest.hasDraft());
            return;
        }
        ResumeContent content = ResumeContentGuards.apply(extracted.get(), userMessage);
        renderAndSend(userId, sender, content, ingest.photo(), ingest.pendingName());
    }

    /**
     * 读 pending 文件 / 粘贴正文 / 证件照；证件照-only 时直接渲染并标记 alreadyEmitted。
     *
     * @param userId      用户 ID
     * @param userMessage 本轮文字
     * @param sender      回复通道
     * @return 本轮摄入结果
     * @throws IOException 发送失败
     */
    public ResumeIngest ingest(String userId, String userMessage, ReplySender sender) throws IOException {
        try {
            sender.sendThinkingDelta(userId, "正在整理简历并生成一页 PDF，请稍候…");
        } catch (IOException e) {
            log.warn("简历进度提示发送失败: {}", e.getMessage());
        }

        String pendingName = null;
        byte[] pendingBytes = null;
        boolean preferPaste = ResumeIntent.looksLikePastedResume(userMessage);
        Optional<String> stored = contextMemory.getResumeDraft(userId);
        Optional<String> draftJson = stored == null ? Optional.empty() : stored;
        byte[] incomingPhoto = imageFlowService == null ? null : imageFlowService.peekLastImageBytes(userId);
        boolean capturedPhoto = incomingPhoto != null && incomingPhoto.length > 0;
        if (capturedPhoto) {
            contextMemory.saveResumePhoto(userId, incomingPhoto);
            imageFlowService.takeLastImageBytes(userId);
            log.info("简历本轮贴上证件照 bytes={}", incomingPhoto.length);
        } else {
            log.info("简历本轮无新证件照 userId={} hasStoredPhoto={}",
                    userId, contextMemory.hasResumePhoto(userId));
        }
        byte[] photo = capturedPhoto
                ? incomingPhoto
                : contextMemory.getResumePhoto(userId).orElse(null);

        boolean photoOnly = capturedPhoto && draftJson.isPresent() && !preferPaste
                && !contextMemory.hasPendingFile(userId)
                && !ResumeIntent.needsContentRewrite(userMessage);
        if (photoOnly) {
            Optional<ResumeContent> fromDraft = ResumeContentParser.parse(draftJson.get());
            if (fromDraft.isPresent()) {
                renderAndSend(userId, sender, ResumeContentGuards.apply(fromDraft.get(), userMessage),
                        photo, pendingName);
                return ResumeIngest.emitted();
            }
        }

        String rawText;
        if (preferPaste) {
            rawText = userMessage;
            pendingName = contextMemory.hasPendingFile(userId)
                    ? contextMemory.getPendingFileName(userId) : null;
            log.info("简历采用用户粘贴正文，忽略暂存文件 file={}", pendingName);
        } else if (contextMemory.hasPendingFile(userId)) {
            pendingBytes = contextMemory.getPendingFileBytes(userId);
            pendingName = contextMemory.getPendingFileName(userId);
            rawText = fileExtractionService.extract(
                    pendingName == null ? "" : pendingName,
                    pendingBytes == null ? new byte[0] : pendingBytes);
        } else if (draftJson.isPresent()) {
            rawText = draftJson.get();
            log.info("简历采用上一版草稿修订 userId={} instructionChars={}",
                    userId, userMessage == null ? 0 : userMessage.length());
        } else {
            rawText = userMessage == null ? "" : userMessage;
        }

        int digits = countDigits(rawText);
        log.info("简历原文 chars={} digits={} sample={}",
                rawText == null ? 0 : rawText.length(), digits, previewSample(rawText));

        byte[] pageImage = null;
        if (isPdfName(pendingName) && digits < MIN_SOURCE_DIGITS
                && pendingBytes != null && pendingBytes.length > 0) {
            try {
                sender.sendThinkingDelta(userId, DIGIT_STARVED_NOTE);
            } catch (IOException e) {
                log.warn("简历识图提示发送失败: {}", e.getMessage());
            }
            try {
                pageImage = renderer.renderPreviewJpeg(pendingBytes, PREVIEW_PAGES);
                log.warn("简历 PDF 文本层数字过少 digits={}，改用页面视觉抽取 jpegBytes={}",
                        digits, pageImage == null ? 0 : pageImage.length);
            } catch (Exception e) {
                log.warn("简历页面光栅化失败，仍用文本抽取: {}", e.getMessage());
            }
        }
        return new ResumeIngest(false, draftJson.isPresent(), rawText, pendingName, photo, pageImage);
    }

    /**
     * LLM 结构化抽取（可带页面图）。
     *
     * @param rawText     文本层
     * @param userMessage 用户指令
     * @param pageImage   页面 JPEG；可为 null
     * @return 结构化内容
     */
    public Optional<ResumeContent> extractStage(String rawText, String userMessage, byte[] pageImage) {
        return extractContent(rawText, userMessage, pageImage);
    }

    /**
     * 抽取失败时的用户提示。
     *
     * @param userId 用户 ID
     * @param sender 回复通道
     * @param hasDraft 是否已有上一版草稿
     * @throws IOException 发送失败
     */
    public void replyExtractFailure(String userId, ReplySender sender, boolean hasDraft) throws IOException {
        sender.sendText(userId, hasDraft ? REVISE_FAIL_NOTE : EXTRACT_FAIL_NOTE);
    }

    /**
     * 渲染并外发 PDF，记住草稿与头像。
     *
     * @param userId      用户 ID
     * @param sender      回复通道
     * @param content     已校验内容
     * @param photo       证件照；可为 null
     * @param pendingName 上传文件名；可为 null
     * @throws IOException 发送失败
     */
    public void renderAndSend(String userId, ReplySender sender,
                              ResumeContent content, byte[] photo, String pendingName) throws IOException {
        emitPdf(userId, sender, content, photo, pendingName);
    }

    /**
     * 渲染并外发 PDF，记住草稿与头像。
     *
     * @param userId      用户 ID
     * @param sender      回复通道
     * @param content     已校验内容
     * @param photo       证件照；可为 null
     * @param pendingName 上传文件名；可为 null
     * @throws IOException 发送失败
     */
    private void emitPdf(String userId, ReplySender sender,
                         ResumeContent content, byte[] photo, String pendingName) throws IOException {
        byte[] pdf = renderer.renderFitOnePage(content, photo);
        boolean overOnePage = renderer.pageCount(pdf) > 1;

        String fileName = safePdfFileName(content, pendingName);
        String note = BOUNDARY_NOTE + (overOnePage ? " " + OVER_PAGE_WARN : "");
        sender.sendText(userId, note);
        sender.sendFile(userId, pdf, fileName, "一页简历");
        contextMemory.takeOutboundFile(userId);
        contextMemory.saveResumeDraft(userId, ResumeContentParser.toJson(content));
        contextMemory.clearPendingFile(userId);
        log.info("简历 PDF 已外发 userId={} fileName={} bytes={} overOnePage={} hasPhoto={}",
                userId, fileName, pdf == null ? 0 : pdf.length, overOnePage, photo != null && photo.length > 0);
    }

    /**
     * 简历流程里本轮若有缓存图片，一律当作证件照（不要求指令里出现「生成」）。
     *
     * @param userMessage 用户文字或合成 prompt；未使用，保留兼容测试
     * @param hasDraft    是否已有上一版简历；未使用
     * @return 始终 true
     */
    static boolean shouldKeepAsResumePhoto(String userMessage, boolean hasDraft) {
        return true;
    }

    /**
     * 生成安全的 PDF 文件名：sanitize 后强制 {@code .pdf} 后缀。
     *
     * @param content     简历内容（取姓名作默认名）
     * @param pendingName 上传文件名；可为 null
     * @return 安全文件名
     */
    static String safePdfFileName(ResumeContent content, String pendingName) {
        String preferred;
        String name = content == null || content.basics() == null ? "" : content.basics().name();
        if (name != null && !name.isBlank()) {
            preferred = name.trim() + "-一页简历.pdf";
        } else if (pendingName != null && !pendingName.isBlank()) {
            preferred = pendingName;
        } else {
            preferred = "一页简历.pdf";
        }
        String sanitized = FileNames.sanitize(preferred);
        int dot = sanitized.lastIndexOf('.');
        if (dot >= 0) {
            return sanitized.substring(0, dot) + ".pdf";
        }
        return sanitized + ".pdf";
    }

    /**
     * 优先带页面图抽取；视觉失败时回退纯文本。
     *
     * @param rawText     文本层
     * @param instruction 用户指令
     * @param pageImage   页面 JPEG；可为 null
     * @return 结构化内容
     */
    private Optional<ResumeContent> extractContent(String rawText, String instruction, byte[] pageImage) {
        if (pageImage != null && pageImage.length > 0) {
            Optional<ResumeContent> fromVision = extractor.extractAndCompact(rawText, instruction, pageImage);
            if (fromVision.isPresent()) {
                return fromVision;
            }
            log.warn("简历视觉抽取失败，回退文本层");
        }
        return extractor.extractAndCompact(rawText, instruction);
    }

    /**
     * 统计 ASCII 与全角数字个数，用于判断 PDF 文本层是否丢掉了 0-9。
     *
     * @param text 抽取文本；null 视为 0
     * @return 数字字符个数
     */
    static int countDigits(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= '０' && c <= '９')) {
                n++;
            }
        }
        return n;
    }

    /**
     * 判断上传文件是否为 PDF。
     *
     * @param fileName 文件名；可为 null
     * @return 后缀为 .pdf 时 true
     */
    static boolean isPdfName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    /**
     * 压缩空白后截取抽样，便于对照「文本层是否已丢数字」。
     *
     * @param text 原文
     * @return 不超过 160 字的单行抽样
     */
    static String previewSample(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String collapsed = text.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= 160 ? collapsed : collapsed.substring(0, 160);
    }

    /**
     * 简历图 ingest 节点产出：原文、证件照、页面图；alreadyEmitted 表示证件照-only 已外发。
     *
     * @param alreadyEmitted 本轮已完成外发，后续节点应跳过
     * @param hasDraft       是否有上一版草稿（决定抽取失败文案）
     * @param rawText        待抽取文本
     * @param pendingName    上传文件名；可为 null
     * @param photo          证件照；可为 null
     * @param pageImage      PDF 页面 JPEG；可为 null
     */
    public record ResumeIngest(
            boolean alreadyEmitted,
            boolean hasDraft,
            String rawText,
            String pendingName,
            byte[] photo,
            byte[] pageImage) {

        /**
         * 证件照-only 已渲染外发，后续节点应跳过。
         *
         * @return 已外发的摄入结果
         */
        public static ResumeIngest emitted() {
            return new ResumeIngest(true, false, "", null, null, null);
        }
    }
}
