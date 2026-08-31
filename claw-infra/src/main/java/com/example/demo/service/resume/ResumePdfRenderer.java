package com.example.demo.service.resume;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 将 {@link ResumeContent} 套入 classic-single 印刷风模板并渲染为 PDF 字节。
 *
 * <p>校招实习常见顺序：教育背景（含证书/荣誉）→ 专业技能 → 实习 → 项目。
 * 大姓名、联系方式一行、可选右上角证件照、蓝圆形图标分区、日期右对齐。使用 openhtmltopdf（PDFBox 后端）；
 * 中文字体优先 classpath {@code resume/fonts/}，否则回退本机常见中文字体。另注册西文/数字字体，
 * 避免黑体子集不含 ASCII 数字导致电话、日期空白。</p>
 */
@Slf4j
@Service
public class ResumePdfRenderer {

    static {
        // PDFBox 首次解析内置 Courier 会扫描系统字体目录；指定缓存目录减少重复全量扫描
        String cache = System.getProperty("java.io.tmpdir");
        if (cache != null && !cache.isBlank()) {
            System.setProperty("pdfbox.fontcache", cache);
        }
    }

    private static final String TEMPLATE_PATH = "/resume/templates/classic-single.html";
    private static final String FONT_FAMILY = "ResumeCJK";
    private static final String LATIN_FAMILY = "ResumeLatin";
    private static final String FONTS_CLASSPATH_DIR = "resume/fonts/";
    /** 正常一页简历的默认正文字号（约 Word 五号）。 */
    static final String DEFAULT_BASE_FONT = "11pt";
    /** 达到此长度视为分类说明，独立成行；更短且无冒号视为关键词，可用顿号并排。 */
    static final int MIN_STACKED_SKILL_CHARS = 16;
    /** 分类之间的分隔：句号+顿号、分号、顿号后接「熟悉/了解…」，不必带「Java：」。 */
    private static final String SKILL_CATEGORY_SPLIT =
            "。\\s*、\\s*|；\\s*|、\\s*(?=熟悉|了解|掌握|具备|能够)|(?<=。)\\s*(?=\\S{1,16}[：:])";

    private static final String[] CLASSPATH_FONT_CANDIDATES = {
            "NotoSansSC-Regular.ttf",
            "NotoSansSC-Regular.otf",
            "NotoSansSC.ttf",
            "NotoSansSC.otf",
            "SourceHanSansSC-Regular.ttf",
            "SourceHanSansSC-Regular.otf"
    };

    private static final List<Path> LATIN_FONT_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\arial.ttf"),
            Path.of("C:\\Windows\\Fonts\\calibri.ttf"),
            Path.of("C:\\Windows\\Fonts\\tahoma.ttf"),
            Path.of("/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf"),
            Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
    );

    private static final List<Path> LATIN_BOLD_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\arialbd.ttf"),
            Path.of("C:\\Windows\\Fonts\\calibrib.ttf"),
            Path.of("/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"),
            Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")
    );

    private static final List<Path> SYSTEM_FONT_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\simhei.ttf"),
            Path.of("C:\\Windows\\Fonts\\msyh.ttc"),
            Path.of("C:\\Windows\\Fonts\\simsun.ttc"),
            Path.of("/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc"),
            Path.of("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"),
            Path.of("/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"),
            Path.of("/System/Library/Fonts/PingFang.ttc")
    );

    private static final List<Path> CJK_BOLD_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\msyhbd.ttc"),
            Path.of("C:\\Windows\\Fonts\\msyhbd.ttf"),
            Path.of("/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc"),
            Path.of("/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc")
    );

    private static final String[] CLASSPATH_BOLD_CANDIDATES = {
            "NotoSansSC-Bold.ttf",
            "NotoSansSC-Bold.otf",
            "SourceHanSansSC-Bold.ttf",
            "SourceHanSansSC-Bold.otf"
    };

    private final String templateHtml;

    /**
     * 加载 classpath 模板；字体在每次渲染时解析（便于测试环境回退）。
     */
    public ResumePdfRenderer() {
        this.templateHtml = loadTemplate();
    }

    /**
     * 将简历内容渲染为 PDF 字节数组。
     *
     * @param content 已结构化的简历内容（须含姓名）
     * @return PDF 文件字节；以 {@code %PDF} 开头
     * @throws IllegalArgumentException content 或姓名无效
     * @throws IllegalStateException    无可用中文字体或渲染失败
     */
    public byte[] render(ResumeContent content) {
        return render(content, false);
    }

    /**
     * 将简历内容渲染为 PDF；{@code compact=true} 时使用更紧的字号与间距，尽量收进一页。
     *
     * @param content 已结构化的简历内容（须含姓名）
     * @param compact 是否启用紧凑版式
     * @return PDF 文件字节；以 {@code %PDF} 开头
     * @throws IllegalArgumentException content 或姓名无效
     * @throws IllegalStateException    无可用中文字体或渲染失败
     */
    public byte[] render(ResumeContent content, boolean compact) {
        return render(content, compact ? "compact" : "");
    }

    /**
     * 将简历内容渲染为 PDF，并指定 body class。
     *
     * @param content   已结构化的简历内容（须含姓名）
     * @param bodyClass 模板 body class，空串为默认版式
     * @return PDF 文件字节；以 {@code %PDF} 开头
     * @throws IllegalArgumentException content 或姓名无效
     * @throws IllegalStateException    无可用中文字体或渲染失败
     */
    public byte[] render(ResumeContent content, String bodyClass) {
        return render(content, bodyClass, DEFAULT_BASE_FONT);
    }

    /**
     * 保留全部要点：先按正常一页简历字号排，超出 A4 再逐步缩小。
     *
     * @param content 已结构化的简历内容（须含姓名）
     * @return PDF 文件字节
     */
    public byte[] renderFitOnePage(ResumeContent content) {
        return renderFitOnePage(content, null);
    }

    /**
     * 保留全部要点并尽量收进一页；有证件照时嵌在右上角。
     *
     * @param content 已结构化的简历内容（须含姓名）
     * @param photo   用户证件照原始字节；可为 null
     * @return PDF 文件字节
     */
    public byte[] renderFitOnePage(ResumeContent content, byte[] photo) {
        String[] fonts = {"12pt", "11.5pt", "11pt", "10.5pt", "10pt", "9.5pt", "9pt"};
        byte[] pdf = new byte[0];
        for (String font : fonts) {
            pdf = render(content, "", font, photo);
            int pages = pageCount(pdf);
            log.info("简历排版 baseFont={} pages={} contentBottomPt={}",
                    font, pages, contentBottomPt(pdf));
            if (pages <= 1) {
                return pdf;
            }
        }
        return pdf;
    }

    /**
     * 将简历内容渲染为 PDF，并指定 body class 与基准字号。
     *
     * @param content   已结构化的简历内容（须含姓名）
     * @param bodyClass 模板 body class；可为空
     * @param baseFont  CSS 基准字号，如 {@code 10.5pt}
     * @return PDF 文件字节；以 {@code %PDF} 开头
     * @throws IllegalArgumentException content 或姓名无效
     * @throws IllegalStateException    无可用中文字体或渲染失败
     */
    public byte[] render(ResumeContent content, String bodyClass, String baseFont) {
        return render(content, bodyClass, baseFont, null);
    }

    /**
     * 将简历内容渲染为 PDF，并可嵌入右上角证件照。
     *
     * @param content   已结构化的简历内容（须含姓名）
     * @param bodyClass 模板 body class；可为空
     * @param baseFont  CSS 基准字号，如 {@code 10.5pt}
     * @param photo     证件照原始字节；可为 null
     * @return PDF 文件字节；以 {@code %PDF} 开头
     * @throws IllegalArgumentException content 或姓名无效
     * @throws IllegalStateException    无可用中文字体或渲染失败
     */
    public byte[] render(ResumeContent content, String bodyClass, String baseFont, byte[] photo) {
        if (content == null || content.basics() == null
                || content.basics().name() == null || content.basics().name().isBlank()) {
            throw new IllegalArgumentException("简历内容缺少姓名");
        }
        String html = fillTemplate(content, bodyClass, baseFont, photo);
        FontResource cjk = resolveFont();
        FontResource cjkBold = resolveCjkBoldFont();
        FontResource latin = resolveLatinFont();
        FontResource latinBold = resolveLatinBoldFont();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            if (latin != null) {
                registerFontFace(builder, latin, LATIN_FAMILY, 400);
                registerFontFace(builder, latinBold != null ? latinBold : latin, LATIN_FAMILY, 700);
            }
            registerFontFace(builder, cjk, FONT_FAMILY, 400);
            registerFontFace(builder, cjkBold != null ? cjkBold : cjk, FONT_FAMILY, 700);
            builder.useDefaultPageSize(210, 297, PdfRendererBuilder.PageSizeUnits.MM);
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("简历 PDF 渲染失败: " + e.getMessage(), e);
        } finally {
            cjk.close();
            if (cjkBold != null) {
                cjkBold.close();
            }
            if (latin != null) {
                latin.close();
            }
            if (latinBold != null) {
                latinBold.close();
            }
        }
    }

    /**
     * 将 PDF 前若干页光栅化为 JPEG，供文本层缺数字时走视觉抽取。
     *
     * @param pdf      原始 PDF 字节
     * @param maxPages 最多渲染页数，至少 1
     * @return JPEG 字节
     * @throws IllegalArgumentException pdf 为空
     * @throws IllegalStateException    光栅化失败
     */
    public byte[] renderPreviewJpeg(byte[] pdf, int maxPages) {
        if (pdf == null || pdf.length == 0) {
            throw new IllegalArgumentException("pdf 为空");
        }
        int limit = Math.max(1, maxPages);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            if (doc.getNumberOfPages() <= 0) {
                throw new IllegalStateException("PDF 无页面");
            }
            PDFRenderer pdfRenderer = new PDFRenderer(doc);
            int pages = Math.min(doc.getNumberOfPages(), limit);
            List<BufferedImage> images = new ArrayList<>(pages);
            for (int i = 0; i < pages; i++) {
                images.add(toRgb(pdfRenderer.renderImageWithDPI(i, 120)));
            }
            BufferedImage stacked = stackVertically(images);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(stacked, "jpg", out)) {
                throw new IllegalStateException("无法编码 JPEG");
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("简历页面光栅化失败: " + e.getMessage(), e);
        }
    }

    private static final float A4_HEIGHT_PT = 841.89f;

    /**
     * 读取 PDF 页数（供 Workflow 判断是否超一页）。
     *
     * <p>若引擎把内容画在一张超高页面上（未按 A4 分页），按 A4 高度折算页数，
     * 避免日志显示一页、阅读器却是两页。</p>
     *
     * @param pdf PDF 字节
     * @return 页数
     * @throws IllegalArgumentException pdf 为空
     * @throws IllegalStateException    无法解析 PDF
     */
    public int pageCount(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw new IllegalArgumentException("pdf 为空");
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int n = doc.getNumberOfPages();
            if (n <= 0) {
                return n;
            }
            int visual = 0;
            for (int i = 0; i < n; i++) {
                float height = doc.getPage(i).getMediaBox().getHeight();
                visual += Math.max(1, (int) Math.ceil((height / A4_HEIGHT_PT) - 0.04f));
            }
            return visual;
        } catch (IOException e) {
            throw new IllegalStateException("无法读取 PDF 页数: " + e.getMessage(), e);
        }
    }

    /**
     * 读取首页文字相对页顶的最大 Y（点）。用于判断内容是否顶到页底。
     *
     * @param pdf PDF 字节
     * @return 最大文字 Y；无法解析时返回 0
     */
    public float contentBottomPt(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            return 0f;
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            if (doc.getNumberOfPages() <= 0) {
                return 0f;
            }
            BottomStripper stripper = new BottomStripper();
            stripper.getText(doc);
            return stripper.maxY;
        } catch (IOException e) {
            log.warn("无法读取简历文字高度: {}", e.getMessage());
            return 0f;
        }
    }

    private static final class BottomStripper extends org.apache.pdfbox.text.PDFTextStripper {
        private float maxY;

        private BottomStripper() throws IOException {
        }

        @Override
        protected void writeString(String string, List<org.apache.pdfbox.text.TextPosition> textPositions)
                throws IOException {
            super.writeString(string, textPositions);
            for (org.apache.pdfbox.text.TextPosition pos : textPositions) {
                maxY = Math.max(maxY, pos.getYDirAdj());
            }
        }
    }

    /**
     * 将内容填入 HTML 模板（供渲染与单测断言分区）。
     *
     * @param content 已校验的简历内容
     * @return 填好占位符的 HTML
     */
    String fillTemplate(ResumeContent content) {
        return fillTemplate(content, false);
    }

    /**
     * 将内容填入 HTML 模板。
     *
     * @param content 已校验的简历内容
     * @param compact 是否加上紧凑版式 class
     * @return 填好占位符的 HTML
     */
    String fillTemplate(ResumeContent content, boolean compact) {
        return fillTemplate(content, compact ? "compact" : "", DEFAULT_BASE_FONT);
    }

    /**
     * 将内容填入 HTML 模板。
     *
     * @param content   已校验的简历内容
     * @param bodyClass body class
     * @return 填好占位符的 HTML
     */
    String fillTemplate(ResumeContent content, String bodyClass) {
        return fillTemplate(content, bodyClass, DEFAULT_BASE_FONT);
    }

    /**
     * 将内容填入 HTML 模板。
     *
     * @param content   已校验的简历内容
     * @param bodyClass body class
     * @param baseFont  基准字号，如 {@code 10.5pt}
     * @return 填好占位符的 HTML
     */
    String fillTemplate(ResumeContent content, String bodyClass, String baseFont) {
        return fillTemplate(content, bodyClass, baseFont, null);
    }

    /**
     * 将内容填入 HTML 模板，可选右上角证件照。
     *
     * @param content   已校验的简历内容
     * @param bodyClass body class
     * @param baseFont  基准字号，如 {@code 10.5pt}
     * @param photo     证件照原始字节；可为 null
     * @return 填好占位符的 HTML
     */
    String fillTemplate(ResumeContent content, String bodyClass, String baseFont, byte[] photo) {
        ResumeContent.Basics b = content.basics();
        List<String> techTerms = ResumeTechEmphasis.termsFrom(content.skills());
        String education = buildEducation(
                content.education(), content.certificates(), content.awards(), techTerms);
        String skills = buildProfessionalSkills(content.skills(), techTerms);
        String other = buildOther(content.hobbies(), content.languages());
        return templateHtml
                .replace("{{BASE_FONT}}", baseFont == null || baseFont.isBlank() ? DEFAULT_BASE_FONT : baseFont)
                .replace("{{COMPACT_CLASS}}", bodyClass == null ? "" : bodyClass)
                .replace("{{NAME}}", "<strong>" + pdfText(b.name()) + "</strong>")
                .replace("{{CONTACT}}", buildContact(b))
                .replace("{{TAGLINE_BLOCK}}", buildStatusBlock(b))
                .replace("{{PROFILE_BLOCK}}", "")
                .replace("{{PHOTO_BLOCK}}", buildPhotoBlock(photo))
                .replace("{{EDUCATION_SECTION}}", education)
                .replace("{{SKILLS_SECTION}}", skills)
                .replace("{{INTERNSHIP_SECTION}}",
                        buildExperienceBlock("实", "实习经历", content.internships(), techTerms))
                .replace("{{EXPERIENCE_SECTION}}",
                        buildExperienceBlock("工", "工作经历", content.experience(), techTerms))
                .replace("{{PROJECTS_SECTION}}", buildProjects(content.projects(), techTerms))
                .replace("{{SUMMARY_SECTION}}", buildSummary(b.summary(), techTerms))
                .replace("{{OTHER_SECTION}}", other);
    }

    /**
     * 生成右上角证件照 HTML；无法解码时留空。
     *
     * @param photo 原始图片字节；可为 null
     * @return {@code <div class="photo">...} 或空串
     */
    static String buildPhotoBlock(byte[] photo) {
        return ResumePhotoEmbed.toJpegDataUri(photo)
                .map(uri -> "<div class=\"photo\"><img src=\"" + uri + "\" width=\"76\" height=\"102\" alt=\"\"/></div>")
                .orElse("");
    }

    private static String buildContact(ResumeContent.Basics b) {
        List<String> parts = new ArrayList<>();
        if (notBlank(b.phone())) {
            parts.add("<span>" + pdfText(b.phone()) + "</span>");
        }
        if (notBlank(b.wechat())) {
            parts.add("<span>微信 " + pdfText(b.wechat()) + "</span>");
        }
        if (notBlank(b.email())) {
            parts.add("<span>" + pdfText(b.email()) + "</span>");
        }
        if (notBlank(b.city())) {
            parts.add("<span>" + pdfText(b.city()) + "</span>");
        }
        return String.join("<span class=\"sep\">|</span>", parts);
    }

    private static String buildStatusBlock(ResumeContent.Basics b) {
        List<String> parts = new ArrayList<>();
        if (notBlank(b.tagline())) {
            for (String piece : b.tagline().split("\\|")) {
                addUniquePart(parts, piece.trim());
            }
        } else {
            addUniquePart(parts, b.targetRole());
            addUniquePart(parts, b.city());
            if (notBlank(b.salary())) {
                addUniquePart(parts, "期望薪资: " + b.salary().trim());
            }
        }
        if (notBlank(b.personal())) {
            for (String piece : b.personal().split("\\|")) {
                addUniquePart(parts, piece.trim());
            }
        }
        if (parts.isEmpty()) {
            return "";
        }
        return "<p class=\"tagline\">" + pdfText(String.join(" | ", parts)) + "</p>";
    }

    private static void addUniquePart(List<String> parts, String piece) {
        if (!notBlank(piece)) {
            return;
        }
        for (String existing : parts) {
            if (existing.equals(piece) || existing.contains(piece) || piece.contains(existing)) {
                return;
            }
        }
        parts.add(piece);
    }

    private static String buildTagline(ResumeContent.Basics b) {
        return buildStatusBlock(b);
    }

    private static String buildProfile(String personal) {
        if (!notBlank(personal)) {
            return "";
        }
        return "<p class=\"tagline\">" + pdfText(personal.trim()) + "</p>";
    }

    private static String buildSummary(String summary, List<String> techTerms) {
        if (!notBlank(summary)) {
            return "";
        }
        StringBuilder paras = new StringBuilder();
        for (String line : summary.split("\\R")) {
            if (!notBlank(line)) {
                continue;
            }
            paras.append("<p class=\"summary-text\">")
                    .append(pdfRich(line.trim(), techTerms))
                    .append("</p>");
        }
        if (paras.isEmpty()) {
            return "";
        }
        return section("评", "自我评价", paras.toString());
    }

    private static String buildEducation(
            List<ResumeContent.Education> list,
            List<String> certificates,
            List<String> awards,
            List<String> techTerms) {
        StringBuilder body = new StringBuilder();
        if (list != null) {
            for (ResumeContent.Education e : list) {
                String sub = joinNonBlank(" · ", e.major(), e.degree(), e.college(), e.city());
                body.append("<div class=\"item\">")
                        .append(itemHead(e.school(), e.time(), techTerms));
                if (notBlank(sub)) {
                    body.append("<p class=\"item-sub\">").append(pdfText(sub)).append("</p>");
                }
                body.append(bullets(educationBullets(e.bullets()), techTerms)).append("</div>");
            }
        }
        appendKv(body, "证书", certificates);
        appendKv(body, "荣誉", awards);
        if (body.isEmpty()) {
            return "";
        }
        return section("教", "教育背景", body.toString());
    }

    private static String buildExperienceBlock(
            String icon, String title, List<ResumeContent.Experience> list, List<String> techTerms) {
        if (list == null || list.isEmpty()) {
            return "";
        }
        StringBuilder body = new StringBuilder();
        for (ResumeContent.Experience e : list) {
            String sub = joinNonBlank(" · ", e.title(), e.department(), e.location());
            body.append("<div class=\"item\">")
                    .append(itemHead(e.company(), e.time(), techTerms));
            if (notBlank(sub)) {
                body.append("<p class=\"item-sub\">").append(pdfText(sub)).append("</p>");
            }
            body.append(bullets(e.bullets(), techTerms)).append("</div>");
        }
        return section(icon, title, body.toString());
    }

    private static String buildProjects(List<ResumeContent.Project> list, List<String> techTerms) {
        if (list == null || list.isEmpty()) {
            return "";
        }
        StringBuilder body = new StringBuilder();
        for (ResumeContent.Project p : list) {
            ResumeProjectLayout.Blocks blocks = ResumeProjectLayout.split(p);
            body.append("<div class=\"item\">")
                    .append(itemHead(p.name(), p.time(), techTerms));
            if (notBlank(blocks.techStack())) {
                body.append("<p class=\"project-stack\"><span class=\"kv-label\">技术栈</span>：")
                        .append(pdfRich(blocks.techStack(), techTerms))
                        .append("</p>");
            }
            if (notBlank(blocks.summary())) {
                body.append("<p class=\"project-intro\"><span class=\"kv-label\">项目介绍</span>：")
                        .append(pdfRich(blocks.summary(), techTerms))
                        .append("</p>");
            }
            body.append(bullets(blocks.bullets(), techTerms)).append("</div>");
        }
        return section("项", "项目经历", body.toString());
    }

    private static String buildProfessionalSkills(List<String> skills, List<String> techTerms) {
        StringBuilder body = new StringBuilder();
        List<String> lines = new ArrayList<>();
        for (String line : expandSkillLines(skills)) {
            if (ResumeProjectLayout.isLanguageSkillLine(line)) {
                continue;
            }
            lines.add(line);
        }
        if (shouldStackSkillLines(lines)) {
            for (String line : lines) {
                body.append("<p class=\"kv\">").append(pdfRich(line, techTerms)).append("</p>");
            }
        } else {
            String joined = String.join("、", lines);
            if (notBlank(joined)) {
                body.append("<p class=\"kv\">").append(pdfRich(joined, techTerms)).append("</p>");
            }
        }
        if (body.isEmpty()) {
            return "";
        }
        return section("技", "专业技能", body.toString());
    }

    /**
     * 将技能数组拆成可独立成行的条目。
     *
     * <p>分类描述一行一条；被顿号误拼的长句也会拆开。不必带「Java：」才分段。</p>
     *
     * @param skills 抽取结果；可为 null
     * @return 非空技能行
     */
    static List<String> expandSkillLines(List<String> skills) {
        List<String> lines = new ArrayList<>();
        if (skills == null) {
            return lines;
        }
        for (String raw : skills) {
            if (!notBlank(raw)) {
                continue;
            }
            for (String part : raw.trim().split(SKILL_CATEGORY_SPLIT)) {
                if (!notBlank(part)) {
                    continue;
                }
                lines.addAll(splitLongDunhaoClauses(part.trim()));
            }
        }
        return lines;
    }

    /**
     * 仅当顿号两侧都是长说明（不是 Java、Spring 这种关键词）时拆成多行。
     *
     * @param part 一段技能文本
     * @return 拆开后的行；不够长则原样一条
     */
    static List<String> splitLongDunhaoClauses(String part) {
        String[] bits = part.split("、");
        if (bits.length < 2) {
            return List.of(part);
        }
        for (String bit : bits) {
            if (bit.trim().length() < MIN_STACKED_SKILL_CHARS) {
                return List.of(part);
            }
        }
        List<String> out = new ArrayList<>();
        for (String bit : bits) {
            String line = bit.trim();
            if (notBlank(line)) {
                out.add(line);
            }
        }
        return out.isEmpty() ? List.of(part) : out;
    }

    /**
     * 长说明各占一行；全部是短关键词时才用顿号挤成一段。
     *
     * @param lines 已拆开的技能行
     * @return 应分行排版时 true
     */
    static boolean shouldStackSkillLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return false;
        }
        for (String line : lines) {
            if (!isCompactSkillKeyword(line)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCompactSkillKeyword(String line) {
        return line.length() <= MIN_STACKED_SKILL_CHARS - 1
                && !line.contains("：")
                && !line.contains(":");
    }

    /**
     * 教育栏只保留课程/成绩类要点，去掉误塞进来的技能、证书。
     *
     * @param items 教育 bullets；可为 null
     * @return 过滤后的要点
     */
    static List<String> educationBullets(List<String> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String> kept = new ArrayList<>();
        for (String item : items) {
            if (!notBlank(item) || isEducationForeignBullet(item)) {
                continue;
            }
            kept.add(item);
        }
        return kept;
    }

    private static boolean isEducationForeignBullet(String item) {
        String t = item.trim();
        return t.startsWith("专业技能")
                || t.startsWith("证书")
                || t.startsWith("语言")
                || t.startsWith("荣誉")
                || t.startsWith("爱好")
                || t.startsWith("技能：")
                || t.startsWith("技能:");
    }

    private static String buildOther(List<String> hobbies, List<String> languages) {
        StringBuilder body = new StringBuilder();
        appendKv(body, "语言", languages);
        appendKv(body, "爱好", hobbies);
        if (body.isEmpty()) {
            return "";
        }
        return section("其", "其他", body.toString());
    }

    private static void appendKv(StringBuilder body, String label, List<String> values) {
        String joined = joinList(values);
        if (!notBlank(joined)) {
            return;
        }
        body.append("<p class=\"kv\"><span class=\"kv-label\"><strong>")
                .append(pdfText(label))
                .append("</strong>：</span>")
                .append(pdfText(joined))
                .append("</p>");
    }

    private static String joinList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        List<String> cleaned = new ArrayList<>();
        for (String v : values) {
            if (notBlank(v)) {
                cleaned.add(v.trim());
            }
        }
        return String.join("、", cleaned);
    }

    private static String itemHead(String main, String time, List<String> techTerms) {
        return "<div class=\"item-head\">"
                + "<span class=\"item-meta\">" + pdfText(nullToEmpty(time)) + "</span>"
                + "<span class=\"item-main\"><strong>" + pdfRich(nullToEmpty(main), techTerms) + "</strong></span>"
                + "</div>";
    }

    private static String section(String icon, String title, String bodyHtml) {
        return "<div class=\"section\">"
                + "<div class=\"section-head\">"
                + "<span class=\"icon\">" + escape(icon) + "</span>"
                + "<span class=\"section-title\"><strong>" + escape(title) + "</strong></span>"
                + "</div>"
                + bodyHtml
                + "</div>";
    }

    private static String bullets(List<String> items, List<String> techTerms) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("<ul class=\"bullets\">");
        boolean any = false;
        for (String item : items) {
            if (!notBlank(item)) {
                continue;
            }
            any = true;
            sb.append("<li>").append(pdfRich(item.trim(), techTerms)).append("</li>");
        }
        if (!any) {
            return "";
        }
        sb.append("</ul>");
        return sb.toString();
    }

    private static String joinNonBlank(String sep, String... parts) {
        List<String> cleaned = new ArrayList<>();
        for (String p : parts) {
            if (notBlank(p)) {
                cleaned.add(p.trim());
            }
        }
        return String.join(sep, cleaned);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    /**
     * 写入模板的可见文本：先 HTML 转义，再把 ASCII 数字换成全角。
     *
     * <p>中文黑体子集常画不出 0-9，但能画全角 ０-９；混排时 CSS 西文字体也回退失败。</p>
     *
     * @param raw 原始文本
     * @return 可嵌入 HTML 的文本
     */
    static String pdfText(String raw) {
        return toFullWidthDigits(escape(raw));
    }

    /**
     * 转义后标出技术关键词，供要点与技能栏加粗。
     *
     * @param raw       原始可见文本
     * @param techTerms {@link ResumeTechEmphasis#termsFrom(java.util.Collection)}
     * @return 可嵌入 HTML 的富文本
     */
    static String pdfRich(String raw, List<String> techTerms) {
        return ResumeTechEmphasis.highlight(pdfText(raw), techTerms);
    }

    /**
     * 将 ASCII 数字转为全角数字，供中文字体绘制。
     *
     * @param raw 已转义或纯文本
     * @return 数字已全角化的文本
     */
    static String toFullWidthDigits(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append((char) ('０' + (c - '0')));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * HTML 转义，防止内容注入破坏模板结构。
     *
     * @param raw 原始文本
     * @return 转义后文本
     */
    static String escape(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String loadTemplate() {
        try (InputStream in = ResumePdfRenderer.class.getResourceAsStream(TEMPLATE_PATH)) {
            if (in == null) {
                throw new IllegalStateException("缺少模板: " + TEMPLATE_PATH);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读取简历模板失败", e);
        }
    }

    private static void registerFontFace(
            PdfRendererBuilder builder, FontResource font, String family, int weight) {
        builder.useFont(() -> openFontStream(font), family, weight,
                PdfRendererBuilder.FontStyle.NORMAL, true);
    }

    private static InputStream openFontStream(FontResource font) {
        try {
            return font.openStream();
        } catch (IOException e) {
            throw new UncheckedIOException("打开字体失败", e);
        }
    }

    /**
     * 将多页预览纵向拼接为一张图。
     *
     * @param images 至少一页的 RGB 图
     * @return 拼接后的图
     */
    private static BufferedImage stackVertically(List<BufferedImage> images) {
        if (images.size() == 1) {
            return images.get(0);
        }
        int width = 0;
        int height = 0;
        for (BufferedImage image : images) {
            width = Math.max(width, image.getWidth());
            height += image.getHeight();
        }
        BufferedImage stacked = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = stacked.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            int y = 0;
            for (BufferedImage image : images) {
                g.drawImage(image, 0, y, null);
                y += image.getHeight();
            }
        } finally {
            g.dispose();
        }
        return stacked;
    }

    /**
     * JPEG 编码器不接受带 alpha 的图，统一转成不透明 RGB。
     *
     * @param src PDFBox 渲染结果
     * @return TYPE_INT_RGB 图
     */
    private static BufferedImage toRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    /**
     * 解析西文/数字字体：黑体子集常缺 ASCII 数字，电话和日期会变成空白。
     *
     * @return 可用的 Arial/Calibri 等；找不到时 null，仅用中文字体
     */
    private FontResource resolveLatinFont() {
        return firstExistingFont(LATIN_FONT_CANDIDATES);
    }

    private FontResource resolveLatinBoldFont() {
        return firstExistingFont(LATIN_BOLD_CANDIDATES);
    }

    /**
     * 解析中文粗体字体（微软雅黑 Bold），标题与 {@code <strong>} 用。
     *
     * <p>{@code .ttc} 不能直接交给 TTFParser，须先抽出独立 TTF 字面。</p>
     *
     * @return 粗体资源；找不到时 null，回退常规字体
     */
    private FontResource resolveCjkBoldFont() {
        FontResource fromClasspath = resolveClasspathFont(CLASSPATH_BOLD_CANDIDATES);
        if (fromClasspath != null) {
            return fromClasspath;
        }
        for (Path path : CJK_BOLD_CANDIDATES) {
            FontResource font = loadFontSkippingBrokenTtc(path);
            if (font != null) {
                return font;
            }
        }
        return null;
    }

    private static FontResource firstExistingFont(List<Path> candidates) {
        for (Path path : candidates) {
            FontResource font = loadFontSkippingBrokenTtc(path);
            if (font != null) {
                return font;
            }
        }
        return null;
    }

    /**
     * 加载单个字体文件；TTC 先抽出第 0 个字面，失败则跳过以免 PDF 丢粗体字。
     *
     * @param path 候选字体路径
     * @return 可注册的字体；文件不存在或 TTC 抽出失败时 null
     */
    private static FontResource loadFontSkippingBrokenTtc(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return null;
        }
        if (ResumeTtcFontExtractor.isTtc(path)) {
            byte[] ttf = ResumeTtcFontExtractor.extractFirstFaceCached(path);
            if (ttf == null || ttf.length == 0) {
                log.warn("跳过无法抽出的 TTC 字体: {}", path);
                return null;
            }
            return FontResource.ofBytes(ttf);
        }
        return FontResource.ofFile(path);
    }

    private FontResource resolveFont() {
        FontResource fromClasspath = resolveClasspathFont();
        if (fromClasspath != null) {
            return fromClasspath;
        }
        for (Path path : SYSTEM_FONT_CANDIDATES) {
            FontResource font = loadFontSkippingBrokenTtc(path);
            if (font != null) {
                return font;
            }
        }
        throw new IllegalStateException(
                "未找到中文字体：请将 NotoSansSC 放入 classpath:resume/fonts/，"
                        + "或安装系统字体（如 Windows simhei.ttf / msyh.ttc）。"
                        + "详见 resume/fonts/README.md");
    }

    private FontResource resolveClasspathFont() {
        return resolveClasspathFont(CLASSPATH_FONT_CANDIDATES);
    }

    private FontResource resolveClasspathFont(String[] names) {
        ClassLoader cl = ResumePdfRenderer.class.getClassLoader();
        for (String name : names) {
            String resource = FONTS_CLASSPATH_DIR + name;
            if (cl.getResource(resource) != null) {
                return FontResource.ofClasspath(resource);
            }
        }
        return null;
    }

    /**
     * 可重复打开的字体资源（openhtmltopdf 可能多次读取流）。
     */
    private sealed interface FontResource permits ClasspathFont, FileFont, BytesFont {
        InputStream openStream() throws IOException;

        void close();

        static FontResource ofClasspath(String resourcePath) {
            return new ClasspathFont(resourcePath);
        }

        static FontResource ofFile(Path path) {
            return new FileFont(path);
        }

        static FontResource ofBytes(byte[] bytes) {
            return new BytesFont(bytes);
        }
    }

    private record BytesFont(byte[] bytes) implements FontResource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void close() {
            // 字节数组无额外句柄
        }
    }

    private record ClasspathFont(String resourcePath) implements FontResource {
        @Override
        public InputStream openStream() throws IOException {
            InputStream in = ResumePdfRenderer.class.getClassLoader().getResourceAsStream(resourcePath);
            if (in == null) {
                throw new IOException("classpath 字体不存在: " + resourcePath);
            }
            return in;
        }

        @Override
        public void close() {
            // classpath 流由调用方关闭；无额外句柄
        }
    }

    private record FileFont(Path path) implements FontResource {
        @Override
        public InputStream openStream() throws IOException {
            return Files.newInputStream(path);
        }

        @Override
        public void close() {
            // 文件流由调用方关闭
        }
    }
}
