package com.example.demo.agent.skill.resume;

import com.example.demo.agent.handler.support.ImageFlowService;
import com.example.demo.agent.memory.ContextMemory;
import com.example.demo.service.file.FileExtractionService;
import com.example.demo.service.reply.ReplySender;
import com.example.demo.service.resume.ResumeContent;
import com.example.demo.service.resume.ResumePdfRenderer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link ResumeWorkflowExecutor} 编排单测：成功外发、缺姓名降级、超页仅警告不删要点。
 */
class ResumeWorkflowExecutorTest {

    private ContextMemory contextMemory;
    private FileExtractionService fileExtractionService;
    private ResumeContentExtractor extractor;
    private ResumePdfRenderer renderer;
    private ImageFlowService imageFlowService;
    private ReplySender sender;
    private ResumeWorkflowExecutor executor;

    @BeforeEach
    void setUp() {
        contextMemory = mock(ContextMemory.class);
        fileExtractionService = mock(FileExtractionService.class);
        extractor = mock(ResumeContentExtractor.class);
        renderer = mock(ResumePdfRenderer.class);
        imageFlowService = mock(ImageFlowService.class);
        sender = mock(ReplySender.class);
        executor = new ResumeWorkflowExecutor(
                contextMemory, fileExtractionService, extractor, renderer, imageFlowService);
        lenient().when(contextMemory.getResumeDraft(anyString())).thenReturn(Optional.empty());
        lenient().when(contextMemory.getResumePhoto(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void handle_textInput_savesAndSendsPdfWithTemplateNote() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(false);
        ResumeContent content = sampleContent("张三");
        when(extractor.extractAndCompact(eq("帮我做一页简历，张三，后端"), anyString()))
                .thenReturn(Optional.of(content));
        byte[] pdf = "%PDF-fake".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "帮我做一页简历，张三，后端", sender);

        ArgumentCaptor<String> textCaptor = ArgumentCaptor.forClass(String.class);
        verify(sender).sendThinkingDelta(eq("u1"), contains("请稍候"));
        verify(sender).sendText(eq("u1"), textCaptor.capture());
        assertTrue(textCaptor.getValue().contains("模板"));
        assertTrue(textCaptor.getValue().contains("原版式"));

        verify(contextMemory).takeOutboundFile("u1");
        verify(contextMemory).saveResumeDraft(eq("u1"), contains("张三"));
        verify(contextMemory, never()).saveOutboundFile(anyString(), any(), anyString());
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("张三-一页简历.pdf"), anyString());
        assertTrue(pdf.length >= 4);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        verify(contextMemory).clearPendingFile("u1");
        verify(fileExtractionService, never()).extract(anyString(), any());
        verify(extractor, times(1)).extractAndCompact(anyString(), anyString());
        verify(renderer, never()).renderPreviewJpeg(any(), anyInt());
    }

    @Test
    void handle_extractEmpty_onlySendTextNoFile() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(false);
        when(extractor.extractAndCompact(anyString(), anyString())).thenReturn(Optional.empty());

        executor.handle("u1", "随便聊聊", sender);

        verify(sender).sendText(eq("u1"), contains("姓名"));
        verify(sender, never()).sendFile(anyString(), any(), anyString(), anyString());
        verify(contextMemory, never()).saveResumeDraft(anyString(), anyString());
        verify(contextMemory, never()).saveOutboundFile(anyString(), any(), anyString());
        verify(contextMemory, never()).clearPendingFile(anyString());
        verify(renderer, never()).render(any());
        verify(renderer, never()).render(any(), anyBoolean());
        verify(renderer, never()).renderFitOnePage(any(), any());
    }

    @Test
    void handle_pendingFile_extractsThenSends() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(true);
        when(contextMemory.getPendingFileBytes("u1")).thenReturn(new byte[]{1, 2, 3});
        when(contextMemory.getPendingFileName("u1")).thenReturn("old-resume.pdf");
        when(fileExtractionService.extract("old-resume.pdf", new byte[]{1, 2, 3}))
                .thenReturn("姓名李四，电话13800000000，某司工程师");

        ResumeContent content = sampleContent("李四");
        when(extractor.extractAndCompact(eq("姓名李四，电话13800000000，某司工程师"), eq("压成一页")))
                .thenReturn(Optional.of(content));
        byte[] pdf = "%PDF-2".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "压成一页", sender);

        verify(fileExtractionService).extract("old-resume.pdf", new byte[]{1, 2, 3});
        verify(renderer, never()).renderPreviewJpeg(any(), anyInt());
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("李四-一页简历.pdf"), anyString());
        verify(contextMemory).clearPendingFile("u1");
        verify(contextMemory).takeOutboundFile("u1");
        verify(contextMemory, never()).saveOutboundFile(anyString(), any(), anyString());
    }

    @Test
    void handle_pendingFileButPastedResume_usesPasteNotOldPdf() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(true);
        when(contextMemory.getPendingFileName("u1")).thenReturn("柯政模板简历.pdf");
        String paste = "帮我生成一页版的简历，这是简历内容：柯政\n"
                + "13516567785 南京\n在读 Java 5k-7k\n"
                + "教育经历\n南京工业大学浦江学院\n实习经历\n优课达 java实习生\n"
                + "项目经历\n拼团营销交易系统\n基于 DDD 完成分层";
        ResumeContent content = sampleContent("柯政");
        when(extractor.extractAndCompact(eq(paste), eq(paste))).thenReturn(Optional.of(content));
        byte[] pdf = "%PDF-paste".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", paste, sender);

        verify(fileExtractionService, never()).extract(anyString(), any());
        verify(renderer, never()).renderPreviewJpeg(any(), anyInt());
        verify(extractor).extractAndCompact(eq(paste), eq(paste));
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
        verify(contextMemory).clearPendingFile("u1");
    }

    @Test
    void handle_pendingPdfWithoutDigits_usesPageImage() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(true);
        byte[] src = new byte[]{9, 9, 9};
        when(contextMemory.getPendingFileBytes("u1")).thenReturn(src);
        when(contextMemory.getPendingFileName("u1")).thenReturn("柯政模板简历.pdf");
        when(fileExtractionService.extract(eq("柯政模板简历.pdf"), eq(src)))
                .thenReturn("柯政 微信 kz 邮箱 @qq.com 期望薪资 k-k 日期 --");
        byte[] jpeg = new byte[]{10, 20, 30};
        when(renderer.renderPreviewJpeg(src, ResumeWorkflowExecutor.PREVIEW_PAGES)).thenReturn(jpeg);

        ResumeContent content = sampleContent("柯政");
        when(extractor.extractAndCompact(contains("柯政"), eq("压成一页"), eq(jpeg)))
                .thenReturn(Optional.of(content));
        byte[] pdf = "%PDF-v".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "压成一页", sender);

        verify(renderer).renderPreviewJpeg(src, ResumeWorkflowExecutor.PREVIEW_PAGES);
        verify(extractor).extractAndCompact(contains("柯政"), eq("压成一页"), eq(jpeg));
        verify(sender).sendThinkingDelta(eq("u1"), contains("数字"));
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
    }

    @Test
    void countDigits_countsAsciiAndFullwidth() {
        assertEquals(0, ResumeWorkflowExecutor.countDigits("kz @qq.com k-k --"));
        assertEquals(11, ResumeWorkflowExecutor.countDigits("13516567785"));
        assertEquals(2, ResumeWorkflowExecutor.countDigits("６k-８k"));
        assertTrue(ResumeWorkflowExecutor.isPdfName("柯政模板简历.PDF"));
        assertFalse(ResumeWorkflowExecutor.isPdfName("note.docx"));
    }

    @Test
    void handle_overOnePage_warnsWithoutDroppingBullets() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(false);
        ResumeContent first = sampleContent("王五");
        when(extractor.extractAndCompact(eq("超长简历内容"), anyString()))
                .thenReturn(Optional.of(first));

        byte[] pdf1 = "%PDF-long".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf1);
        when(renderer.pageCount(pdf1)).thenReturn(2);

        executor.handle("u1", "超长简历内容", sender);

        verify(extractor, times(1)).extractAndCompact(anyString(), anyString());
        ArgumentCaptor<String> textCaptor = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), textCaptor.capture());
        assertTrue(textCaptor.getValue().contains("模板"));
        assertTrue(textCaptor.getValue().contains("两页") || textCaptor.getValue().contains("超过"));
        verify(contextMemory).takeOutboundFile("u1");
        verify(contextMemory, never()).saveOutboundFile(anyString(), any(), anyString());
        verify(sender).sendFile(eq("u1"), eq(pdf1), anyString(), anyString());
    }

    @Test
    void handle_shortEdit_usesSavedDraftNotUserMessageAlone() throws Exception {
        ResumeContent draft = sampleContent("柯政");
        String json = com.example.demo.service.resume.ResumeContentParser.toJson(draft);
        when(contextMemory.getResumeDraft("u1")).thenReturn(Optional.of(json));
        when(extractor.extractAndCompact(eq(json), eq("把专业技能分段"))).thenReturn(Optional.of(draft));
        byte[] pdf = "%PDF-edit".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "把专业技能分段", sender);

        verify(extractor).extractAndCompact(eq(json), eq("把专业技能分段"));
        verify(fileExtractionService, never()).extract(anyString(), any());
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
        verify(contextMemory).saveResumeDraft(eq("u1"), contains("柯政"));
    }

    @Test
    void handle_longEditInstruction_stillUsesDraft() throws Exception {
        ResumeContent draft = sampleContent("柯政");
        String json = com.example.demo.service.resume.ResumeContentParser.toJson(draft);
        String instruction = "专业技能里面的语言还没删掉，还有技术栈不要和后面的内容作为同一样式，"
                + "要有区分，能一眼看见技术栈，在加项目介绍，在技术栈前面："
                + "拼团：本项目是对接商城的拼团营销系统。".repeat(20);
        assertTrue(instruction.length() > 400);
        when(contextMemory.getResumeDraft("u1")).thenReturn(Optional.of(json));
        when(extractor.extractAndCompact(eq(json), eq(instruction))).thenReturn(Optional.of(draft));
        byte[] pdf = "%PDF-long-edit".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), any())).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", instruction, sender);

        verify(extractor).extractAndCompact(eq(json), eq(instruction));
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
    }

    @Test
    void handle_reviseExtractEmpty_keepsDraftAndDoesNotAskReupload() throws Exception {
        ResumeContent draft = sampleContent("柯政");
        String json = com.example.demo.service.resume.ResumeContentParser.toJson(draft);
        when(contextMemory.getResumeDraft("u1")).thenReturn(Optional.of(json));
        when(extractor.extractAndCompact(eq(json), anyString())).thenReturn(Optional.empty());

        executor.handle("u1", "把专业技能分段", sender);

        ArgumentCaptor<String> textCaptor = ArgumentCaptor.forClass(String.class);
        verify(sender).sendText(eq("u1"), textCaptor.capture());
        assertTrue(textCaptor.getValue().contains("上一版"));
        assertFalse(textCaptor.getValue().contains("重新上传"));
        verify(sender, never()).sendFile(anyString(), any(), anyString(), anyString());
        verify(contextMemory, never()).saveResumeDraft(anyString(), anyString());
    }

    @Test
    void handle_photoOnly_rerendersDraftWithoutLlm() throws Exception {
        ResumeContent draft = sampleContent("柯政");
        String json = com.example.demo.service.resume.ResumeContentParser.toJson(draft);
        byte[] photo = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3};
        when(contextMemory.getResumeDraft("u1")).thenReturn(Optional.of(json));
        when(contextMemory.hasPendingFile("u1")).thenReturn(false);
        when(imageFlowService.peekLastImageBytes("u1")).thenReturn(photo);
        byte[] pdf = "%PDF-photo".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), eq(photo))).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "用户发送了一张图片，视觉描述：证件照\n\n用户问题：请描述这张图片", sender);

        verify(extractor, never()).extractAndCompact(anyString(), anyString());
        verify(contextMemory).saveResumePhoto("u1", photo);
        verify(imageFlowService).takeLastImageBytes("u1");
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
        verify(contextMemory).saveResumeDraft(eq("u1"), contains("柯政"));
    }

    @Test
    void handle_pendingPdfAndCachedPhoto_embedsPhotoEvenWithoutGenerateVerb() throws Exception {
        when(contextMemory.hasPendingFile("u1")).thenReturn(true);
        when(contextMemory.getPendingFileBytes("u1")).thenReturn(new byte[]{1, 2, 3});
        when(contextMemory.getPendingFileName("u1")).thenReturn("柯政简历.pdf");
        when(fileExtractionService.extract("柯政简历.pdf", new byte[]{1, 2, 3}))
                .thenReturn("姓名柯政，电话13800000000");
        ResumeContent content = sampleContent("柯政");
        when(extractor.extractAndCompact(contains("柯政"), anyString())).thenReturn(Optional.of(content));
        byte[] photo = new byte[]{(byte) 0xFF, (byte) 0xD8, 4, 5};
        when(imageFlowService.peekLastImageBytes("u1")).thenReturn(photo);
        byte[] pdf = "%PDF-both".getBytes(StandardCharsets.UTF_8);
        when(renderer.renderFitOnePage(any(), eq(photo))).thenReturn(pdf);
        when(renderer.pageCount(pdf)).thenReturn(1);

        executor.handle("u1", "用户发送了一个文件（柯政简历.pdf）。请总结这个文件的内容", sender);

        verify(renderer).renderFitOnePage(any(), eq(photo));
        verify(contextMemory).saveResumePhoto("u1", photo);
        verify(sender).sendFile(eq("u1"), eq(pdf), eq("柯政-一页简历.pdf"), anyString());
    }

    @Test
    void safePdfFileName_forcesPdfExtension() {
        ResumeContent content = sampleContent("赵六");
        assertEquals("赵六-一页简历.pdf", ResumeWorkflowExecutor.safePdfFileName(content, "x.docx"));
        assertEquals("resume.pdf", ResumeWorkflowExecutor.safePdfFileName(
                new ResumeContent(new ResumeContent.Basics(" ", "", "", "", "", "", "", "", "", ""),
                        List.of(), List.of(), List.of(), List.of(), List.of(),
                        List.of(), List.of(), List.of(), List.of()),
                "resume.docx"));
    }

    private static ResumeContent sampleContent(String name) {
        return new ResumeContent(
                new ResumeContent.Basics(name, "", "", "", "", "", "", "", "", ""),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of("Java"),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }
}
