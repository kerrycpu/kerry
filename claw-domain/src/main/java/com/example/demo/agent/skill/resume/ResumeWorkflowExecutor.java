package com.example.demo.agent.skill.resume;

import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.file.FileExtractionService;
import com.example.demo.service.file.FileNames;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.service.resume.ResumeContent;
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
 * 成功后直接 {@link ReplySender#sendFile} 下发真 PDF；已外发的副本不再留给下一轮 Chat。</p>
 */
@Slf4j
@Component
public class ResumeWorkflowExecutor {

    private static final String BOUNDARY_NOTE =
            "已按模板重排生成简历 PDF，不保证原版式（非原文件挤成一页）。";
    private static final String OVER_PAGE_WARN = "排版已尽量收紧，若仍显示两页请把 PDF 发回。";
    private static final String EXTRACT_FAIL_NOTE =
            "未能整理出有效简历（至少需要姓名）。请补充文字描述，或重新上传可选中文字的简历文件后重试。";
    private static final String DIGIT_STARVED_NOTE = "原件文字层缺少电话或日期数字，正在按页面识别…";
    /** 少于一个手机号的数字量，视为 PDF 文本层丢了 0-9。 */
    static final int MIN_SOURCE_DIGITS = 8;
    /** 文本层缺数字时最多光栅化的页数。 */
    static final int PREVIEW_PAGES = 2;

    private final ContextMemory contextMemory;
    private final FileExtractionService fileExtractionService;
    private final ResumeContentExtractor extractor;
    private final ResumePdfRenderer renderer;

    /**
     * @param contextMemory         会话上下文（pending 文件 / outbound）
     * @param fileExtractionService 上传文件文本抽取
     * @param extractor             LLM 结构化与精简
     * @param renderer              HTML 模板 → PDF
     */
    public ResumeWorkflowExecutor(
            ContextMemory contextMemory,
            FileExtractionService fileExtractionService,
            ResumeContentExtractor extractor,
            ResumePdfRenderer renderer) {
        this.contextMemory = contextMemory;
        this.fileExtractionService = fileExtractionService;
        this.extractor = extractor;
        this.renderer = renderer;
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
        try {
            sender.sendThinkingDelta(userId, "正在整理简历并生成一页 PDF，请稍候…");
        } catch (IOException e) {
            log.warn("简历进度提示发送失败: {}", e.getMessage());
        }

        String pendingName = null;
        byte[] pendingBytes = null;
        String rawText;
        boolean preferPaste = ResumeIntent.looksLikePastedResume(userMessage);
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

        Optional<ResumeContent> extracted = extractContent(rawText, userMessage, pageImage);
        if (extracted.isEmpty()) {
            sender.sendText(userId, EXTRACT_FAIL_NOTE);
            return;
        }

        ResumeContent content = extracted.get();
        byte[] pdf = renderer.renderFitOnePage(content);
        boolean overOnePage = renderer.pageCount(pdf) > 1;

        String fileName = safePdfFileName(content, pendingName);
        String note = BOUNDARY_NOTE + (overOnePage ? " " + OVER_PAGE_WARN : "");
        sender.sendText(userId, note);
        sender.sendFile(userId, pdf, fileName, "一页简历");
        contextMemory.takeOutboundFile(userId);

        contextMemory.clearPendingFile(userId);
        log.info("简历 PDF 已外发 userId={} fileName={} overOnePage={}", userId, fileName, overOnePage);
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
}
