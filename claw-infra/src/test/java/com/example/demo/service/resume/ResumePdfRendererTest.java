package com.example.demo.service.resume;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumePdfRenderer} 渲染与页数检测测试。
 *
 * <p>无 classpath 字体时回退系统中文字体（如 Windows {@code simhei.ttf}）。</p>
 */
class ResumePdfRendererTest {

    private ResumePdfRenderer renderer;

    @BeforeEach
    void setUp() {
        renderer = new ResumePdfRenderer();
    }

    @Test
    void fillTemplate_matchesPrintedResumeSections() {
        ResumeContent content = printedStyleResume();

        String html = renderer.fillTemplate(content);

        assertTrue(html.contains("柯政"));
        assertTrue(html.contains("class=\"sep\""));
        assertTrue(html.contains("期望薪资: ６k-８k"));
        assertTrue(html.contains("微信 kz０８４６９"));
        assertTrue(html.contains("１３５１６５６７７８５"));
        assertTrue(html.contains("２７６２７０８４６９@qq.com"));
        assertTrue(html.contains("男 | １９ | 汉 | 群众"));
        assertTrue(html.contains("技术研发部"));
        assertTrue(html.contains("自我评价"));
        assertFalse(html.contains("个人总结"));
        assertTrue(html.contains("教育背景"));
        assertFalse(html.contains("教育经历"));
        assertTrue(html.contains("实习经历"));
        assertTrue(html.contains("优课达"));
        assertFalse(html.contains("工作经历"));
        assertTrue(html.contains("项目经历"));
        assertTrue(html.contains("专业技能"));
        assertFalse(html.contains("技能/证书及其他"));
        assertTrue(html.contains("JLPT N３"));
        assertTrue(html.contains("荣誉"));
        assertFalse(html.contains("荣誉奖项"));
        int edu = html.indexOf("教育背景");
        int skill = html.indexOf("专业技能");
        int intern = html.indexOf("实习经历");
        int project = html.indexOf("项目经历");
        int eval = html.indexOf("自我评价");
        assertTrue(edu < skill && skill < intern && intern < project && project < eval,
                "栏目顺序应为教育背景→专业技能→实习→项目→自我评价");
        assertTrue(html.contains("<strong>教育背景</strong>"));
        assertTrue(html.contains("<strong>柯政</strong>"));
        assertTrue(html.contains("<strong>Spring Boot</strong>") || html.contains("<strong>Redis</strong>"));
        assertTrue(html.contains("<strong>责任链</strong>") || html.contains("<strong>DDD</strong>"));
    }

    @Test
    void fillTemplate_skillCategories_eachOnOwnLine() {
        ResumeContent content = printedStyleResume();
        content = new ResumeContent(
                content.basics(),
                content.education(),
                content.internships(),
                content.experience(),
                content.projects(),
                List.of(
                        "Java：熟悉集合与面向对象。",
                        "后端开发：熟悉 Spring Boot。"),
                content.certificates(),
                content.languages(),
                content.hobbies(),
                content.awards());
        String html = renderer.fillTemplate(content);
        int java = html.indexOf("Java：熟悉集合");
        int backend = html.indexOf("后端开发：熟悉");
        assertTrue(java > 0 && backend > java);
        assertFalse(html.contains("。、"));
        int edu = html.indexOf("教育背景");
        int skill = html.indexOf("专业技能");
        String eduBlock = html.substring(edu, skill);
        assertFalse(eduBlock.contains("专业技能：Java 后端"));
    }

    @Test
    void expandSkillLines_splitsJoinedCategories() {
        List<String> lines = ResumePdfRenderer.expandSkillLines(List.of(
                "Java：熟悉语法。、后端开发：熟悉 Spring。"));
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).startsWith("Java："));
        assertTrue(lines.get(1).startsWith("后端开发："));
    }

    @Test
    void fillTemplate_skillCategories_withoutColon_eachOnOwnLine() {
        ResumeContent content = printedStyleResume();
        content = new ResumeContent(
                content.basics(),
                content.education(),
                content.internships(),
                content.experience(),
                content.projects(),
                List.of(
                        "熟练掌握 Java 基础知识，理解面向对象编程思想。",
                        "熟悉 Spring Boot、Spring MVC 等后端开发框架。",
                        "熟悉 MySQL 数据库，掌握 SQL 编写与事务。"),
                content.certificates(),
                content.languages(),
                content.hobbies(),
                content.awards());
        String html = renderer.fillTemplate(content);
        int skill = html.indexOf("专业技能");
        int intern = html.indexOf("实习经历");
        String skillBlock = html.substring(skill, intern);
        assertTrue(skillBlock.contains("熟练掌握 Java"));
        assertTrue(skillBlock.contains("熟悉 Spring Boot"));
        assertTrue(skillBlock.contains("熟悉 MySQL"));
        assertFalse(skillBlock.contains("思想。、熟悉 Spring"));
        assertEquals(3, skillBlock.split("<p class=\"kv\">").length - 1);
    }

    @Test
    void expandSkillLines_splitsJoinedCategories_withoutColon() {
        List<String> lines = ResumePdfRenderer.expandSkillLines(List.of(
                "熟练掌握 Java 基础知识，理解面向对象。、熟悉 Spring Boot 等后端框架。、熟悉 MySQL 数据库。"));
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).startsWith("熟练掌握 Java"));
        assertTrue(lines.get(1).startsWith("熟悉 Spring"));
        assertTrue(lines.get(2).startsWith("熟悉 MySQL"));
    }

    @Test
    void expandSkillLines_splitsDunhaoBeforeFamiliarWithoutPeriod() {
        List<String> lines = ResumePdfRenderer.expandSkillLines(List.of(
                "了解 JVM 内存结构、类加载机制及 GC 基础原理、熟悉 Redis 常用数据结构及应用场景"));
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("JVM"));
        assertTrue(lines.get(1).startsWith("熟悉 Redis"));
    }

    @Test
    void expandSkillLines_keepsShortKeywordsTogether() {
        List<String> lines = ResumePdfRenderer.expandSkillLines(
                List.of("redis", "spring", "mysql"));
        assertEquals(List.of("redis", "spring", "mysql"), lines);
        assertFalse(ResumePdfRenderer.shouldStackSkillLines(lines));
    }

    @Test
    void fillTemplate_photo_sitsInHeaderRight() throws Exception {
        byte[] jpeg = ResumePhotoEmbedTest.colorJpeg(80, 100, java.awt.Color.BLUE);
        String html = renderer.fillTemplate(printedStyleResume(), "", ResumePdfRenderer.DEFAULT_BASE_FONT, jpeg);
        assertTrue(html.contains("class=\"header\""));
        assertTrue(html.contains("class=\"photo\""));
        assertTrue(html.contains("data:image/jpeg;base64,"));
        int name = html.indexOf("class=\"name\"");
        int photo = html.indexOf("class=\"photo\"");
        assertTrue(name > 0 && photo > name);
    }

    @Test
    void fillTemplate_withoutPhoto_omitsPhotoBlock() {
        String html = renderer.fillTemplate(printedStyleResume());
        assertFalse(html.contains("class=\"photo\""));
        assertTrue(html.contains("class=\"header-main\""));
    }

    @Test
    void render_withPhoto_embedsInPdf() throws Exception {
        byte[] jpeg = ResumePhotoEmbedTest.colorJpeg(80, 100, java.awt.Color.BLUE);
        byte[] pdf = renderer.render(printedStyleResume(), "", ResumePdfRenderer.DEFAULT_BASE_FONT, jpeg);
        assertTrue(startsWithPdfMagic(pdf));
        assertTrue(renderer.pageCount(pdf) >= 1);
    }

    @Test
    void educationBullets_dropsSkillAndCertCopies() {
        List<String> kept = ResumePdfRenderer.educationBullets(List.of(
                "核心课程：数据结构",
                "专业技能：掌握 Java",
                "证书：JLPT N3"));
        assertEquals(List.of("核心课程：数据结构"), kept);
    }

    @Test
    void fillTemplate_keepsLanguagesOutOfSkills() {
        String html = renderer.fillTemplate(printedStyleResume());
        int skill = html.indexOf("专业技能");
        int intern = html.indexOf("实习经历");
        String skillBlock = html.substring(skill, intern);
        assertFalse(skillBlock.contains("语言"));
        assertFalse(skillBlock.contains("普通话"));
    }

    @Test
    void fillTemplate_projectStackAndIntro_notSquareBullets() {
        ResumeContent content = new ResumeContent(
                new ResumeContent.Basics("柯政", "", "", "", "", "", "", "", "", ""),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ResumeContent.Project(
                        "拼团营销",
                        "2026",
                        List.of(
                                "技术栈：Java 21 / Spring Boot / Redis",
                                "项目介绍：对接商城的拼团营销系统。",
                                "通过策略树完成优惠试算"))),
                List.of("Java"),
                List.of(),
                List.of("普通话"),
                List.of(),
                List.of());
        String html = renderer.fillTemplate(content);
        assertTrue(html.contains("class=\"project-stack\""));
        assertTrue(html.contains("class=\"project-intro\""));
        assertTrue(html.contains("２１") || html.contains("21"));
        assertTrue(html.contains("Spring Boot"));
        assertTrue(html.contains("对接商城"));
        assertTrue(html.contains("策略树"));
        int stack = html.indexOf("class=\"project-stack\"");
        int intro = html.indexOf("class=\"project-intro\"");
        int list = html.indexOf("<ul class=\"bullets\">");
        assertTrue(stack > 0 && intro > stack && list > intro);
        String bulletBlock = html.substring(list);
        assertFalse(bulletBlock.contains("技术栈"));
        assertFalse(bulletBlock.contains("项目介绍"));
    }

    @Test
    void fillTemplate_compact_addsBodyClass() {
        String html = renderer.fillTemplate(printedStyleResume(), true);
        assertTrue(html.contains("class=\"compact\""));
    }

    @Test
    void render_shortContent_isPdfAndOnePage() {
        ResumeContent content = shortChineseResume();

        byte[] pdf = renderer.render(content);

        assertTrue(startsWithPdfMagic(pdf), "应以 %PDF 开头");
        assertEquals(1, renderer.pageCount(pdf));
    }

    @Test
    void render_fullStudentResume_fitsOnePage() {
        byte[] pdf = renderer.render(fullStudentResume(), true);

        assertTrue(startsWithPdfMagic(pdf));
        assertEquals(1, renderer.pageCount(pdf), "完整学生简历收紧版式后应为一页");
    }

    @Test
    void render_printedStyleSample_isOnePage() {
        byte[] pdf = renderer.render(printedStyleResume());

        assertTrue(startsWithPdfMagic(pdf));
        assertEquals(1, renderer.pageCount(pdf));
    }

    @Test
    void render_usesA4PageHeight() throws Exception {
        byte[] pdf = renderer.render(shortChineseResume(), true);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            float height = doc.getPage(0).getMediaBox().getHeight();
            assertEquals(841.89f, height, 3.0f, "应为 A4 高度，实际 " + height);
        }
    }

    @Test
    void render_screenshotDenseResume_keepsAllBulletsOnOnePage() throws Exception {
        ResumeContent dense = screenshotDenseResume();
        String html = renderer.fillTemplate(dense);
        int salaryAt = html.indexOf("５k-７k");
        assertTrue(salaryAt >= 0);
        assertEquals(-1, html.indexOf("５k-７k", salaryAt + 1), "状态行不应重复薪资");

        byte[] pdf = renderer.renderFitOnePage(dense);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            MaxYStripper stripper = new MaxYStripper();
            stripper.getText(doc);
            assertEquals(1, renderer.pageCount(pdf), "应靠版式收进一页");
            float bottom = renderer.contentBottomPt(pdf);
            assertTrue(bottom > 560f && bottom < 830f,
                    "应铺满一页而不是挤在上半，contentBottomPt=" + bottom);
            String extracted = stripper.text.replaceAll("\\s+", "");
            assertTrue(extracted.contains("会话状态管理") && extracted.contains("Redis"),
                    "实习第 4 条要点应保留，实际：\n" + stripper.text);
            assertTrue(extracted.contains("责任链") && extracted.contains("策略模式"),
                    "项目技术词应保留，实际：\n" + stripper.text);
            assertTrue(stripper.text.contains("定时任务") || stripper.text.contains("失败补偿"),
                    "项目第 4 条要点应保留");
            assertTrue(stripper.text.contains("荣誉") && stripper.text.contains("技能"));
            assertTrue(stripper.text.contains("JLPT"));
        }
    }

    @Test
    void renderPreviewJpeg_fromRenderedPdf_isJpeg() {
        byte[] pdf = renderer.render(shortChineseResume());

        byte[] jpeg = renderer.renderPreviewJpeg(pdf, 1);

        assertTrue(jpeg.length > 100);
        assertEquals((byte) 0xFF, jpeg[0]);
        assertEquals((byte) 0xD8, jpeg[1]);
    }

    @Test
    void render_keepsAsciiDigitsInExtractedText() throws Exception {
        byte[] pdf = renderer.render(printedStyleResume());
        String text;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            text = new PDFTextStripper().getText(doc);
        }
        assertTrue(text.contains("１３５１６５６７７８５") || text.contains("13516567785"),
                "电话数字应出现在 PDF 文本中，实际：\n" + text);
        assertTrue(text.contains("２７６２７０８４６９") || text.contains("2762708469"),
                "邮箱本地部分应出现在 PDF 文本中，实际：\n" + text);
        assertTrue(text.contains("２０２６") || text.contains("2026"),
                "日期数字应出现在 PDF 文本中，实际：\n" + text);
        assertTrue(text.contains("６k-８k") || text.contains("6k-8k") || text.contains("６k"),
                "薪资数字应出现在 PDF 文本中，实际：\n" + text);
    }

    @Test
    void render_chineseName_doesNotThrow() {
        ResumeContent content = new ResumeContent(
                new ResumeContent.Basics("张三", "13800000000", "zhang@example.com", "武汉",
                        "在读 | 武汉 | Java", "后端工程师", "", "", "", ""),
                List.of(new ResumeContent.Education(
                        "某某大学", "本科", "计算机科学", "计算机学院", "武汉", "2018-2022",
                        List.of("核心课程：Java"))),
                List.of(new ResumeContent.Experience(
                        "某科技", "Java 实习生", "武汉", "2022-今",
                        List.of("负责核心服务开发与维护"), "")),
                List.of(),
                List.of(new ResumeContent.Project(
                        "一页简历工具", "2024",
                        List.of("模板化 HTML 转 PDF"))),
                List.of("Java", "Spring"),
                List.of(),
                List.of("普通话"),
                List.of(),
                List.of());

        byte[] pdf = renderer.render(content);

        assertTrue(startsWithPdfMagic(pdf));
        assertTrue(renderer.pageCount(pdf) >= 1);
    }

    @Test
    void render_veryLongBullets_canExceedOnePage() {
        List<String> longBullets = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            longBullets.add("超长要点第" + i + "条：负责跨团队协作、系统设计、性能优化、监控告警与线上问题排查，"
                    + "并沉淀文档与规范，推动多个模块持续迭代与稳定性提升。");
        }
        ResumeContent content = new ResumeContent(
                new ResumeContent.Basics("李四", "13900000000", "li@example.com", "北京", "", "资深工程师",
                        "", "", "", ""),
                List.of(new ResumeContent.Education(
                        "某某大学", "硕士", "软件工程", "", "", "2015-2018", List.of())),
                List.of(),
                List.of(
                        new ResumeContent.Experience("公司甲", "高级工程师", "", "2018-2021", longBullets, ""),
                        new ResumeContent.Experience("公司乙", "专家", "", "2021-今", longBullets, "")),
                List.of(new ResumeContent.Project("巨型项目", "2020-2024", longBullets)),
                List.of("Java", "Kotlin", "Go", "Kubernetes", "PostgreSQL", "Redis"),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        byte[] pdf = renderer.render(content);

        assertTrue(startsWithPdfMagic(pdf));
        assertTrue(renderer.pageCount(pdf) > 1, "超长内容应超过一页，供精简回路使用");
    }

    @Test
    void toFullWidthDigits_convertsAsciiNumbers() {
        assertEquals("１３５", ResumePdfRenderer.toFullWidthDigits("135"));
        assertEquals("６k-８k", ResumePdfRenderer.toFullWidthDigits("6k-8k"));
        assertEquals("２０２６-０７", ResumePdfRenderer.toFullWidthDigits("2026-07"));
    }

    @Test
    void escape_preventsHtmlInjection() {
        assertEquals("&lt;script&gt;", ResumePdfRenderer.escape("<script>"));
        assertEquals("a&amp;b", ResumePdfRenderer.escape("a&b"));
    }

    private static ResumeContent screenshotDenseResume() {
        return new ResumeContent(
                new ResumeContent.Basics(
                        "柯政",
                        "13516567785",
                        "2762708469@qq.com",
                        "南京",
                        "Java后端工程师 | 南京 | 期望薪资: 5k-7k",
                        "具备 Java 后端开发基础，熟悉 Spring Boot、Redis、MySQL 等常用后端技术栈，能够完成业务系统设计与接口开发。关注 AI 应用开发方向，具备 AI Agent 项目实践，覆盖模型调用、工具调用、RAG 与记忆管理，希望将后端能力与 AI 能力结合落地。",
                        "",
                        "Java后端工程师",
                        "5k-7k",
                        "在读 | Java | 5k-7k"),
                List.of(new ResumeContent.Education(
                        "南京工业大学浦江学院",
                        "本科",
                        "软件工程",
                        "",
                        "南京",
                        "2024.09 - 2028.07",
                        List.of("核心课程：数据结构、算法、数据库原理、操作系统、计算机网络、Java程序设计",
                                "专业技能：Java后端技术栈、AI应用开发实践"))),
                List.of(new ResumeContent.Experience(
                        "优课达（杭州）网络有限公司",
                        "java实习生",
                        "杭州",
                        "2026.07 - 2026.08",
                        List.of("参与基于 Spring Boot 的多通道 AI Agent 助手项目开发",
                                "通过 Function Calling 与 Tool 调用扩展 Agent 能力，对接外部服务",
                                "负责微信与桌面端的消息处理及流式响应适配",
                                "处理 Redis 会话状态管理及第三方接口调用"),
                        "技术研发部")),
                List.of(),
                List.of(
                        new ResumeContent.Project(
                                "多通道 AI Agent 平台（微信 + 桌面）",
                                "2026.05 - 2026.07",
                                List.of("设计 Master Agent 编排架构，统一调度聊天、出行、点餐等能力",
                                        "基于 Function Calling 与 MCP 将外部服务封装为可调用 Tool",
                                        "针对打车、点餐等复杂流程引入 Workflow 状态机，避免模型自由决策导致流程跑偏",
                                        "结合 Redis 与向量检索实现短期/长期记忆，支持语音、图片与流式文本多模态交互")),
                        new ResumeContent.Project(
                                "拼团营销交易系统",
                                "2026.02 - 2026.05",
                                List.of("采用 DDD 分层架构完成交易域建模与应用服务编排",
                                        "使用策略模式实现营销规则动态计算（直减、满减、折扣）",
                                        "通过责任链完成下单校验（库存、拼团状态、优惠叠加）",
                                        "对接支付与成团通知，使用定时任务处理失败补偿"))),
                List.of("redis", "spring", "mysql", "mybatis", "springboot",
                        "熟悉 Cursor、Claude Code、Codex 等 AI 编程工具，能够结合大模型完成代码分析、功能开发、问题排查和测试辅助"),
                List.of("JLPT N3"),
                List.of("普通话", "粤语", "湖北话", "日语"),
                List.of("滑板", "台球", "乒乓球", "羽毛球", "篮球"),
                List.of("2026-2027学年 三等奖学金"));
    }

    private static final class MaxYStripper extends PDFTextStripper {
        private float maxY;
        private String text = "";

        private MaxYStripper() throws java.io.IOException {
        }

        @Override
        protected void writeString(String string, List<TextPosition> textPositions) throws java.io.IOException {
            super.writeString(string, textPositions);
            for (TextPosition pos : textPositions) {
                maxY = Math.max(maxY, pos.getYDirAdj());
            }
        }

        @Override
        public String getText(PDDocument doc) throws java.io.IOException {
            text = super.getText(doc);
            return text;
        }
    }

    private static ResumeContent shortChineseResume() {
        return new ResumeContent(
                new ResumeContent.Basics("张三", "13800000000", "a@b.c", "武汉", "", "求职后端",
                        "", "", "", ""),
                List.of(new ResumeContent.Education(
                        "某某大学", "本科", "CS", "", "", "2018-2022", List.of())),
                List.of(),
                List.of(new ResumeContent.Experience(
                        "Acme", "工程师", "", "2022-今", List.of("做系统"), "")),
                List.of(new ResumeContent.Project("项目A", "2023", List.of("上线"))),
                List.of("Java", "Spring"),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    private static ResumeContent fullStudentResume() {
        return new ResumeContent(
                new ResumeContent.Basics(
                        "柯政",
                        "13516567785",
                        "2762708469@qq.com",
                        "南京",
                        "在读 | 南京 | Java | 5k-7k",
                        "具备 Java 后端开发基础，熟悉 Spring Boot、Redis、MySQL；有 AI Agent 实践，覆盖模型调用、工具调用、RAG 与记忆管理。能从需求拆解系统并完成后端与 AI 能力集成。",
                        "",
                        "Java后端工程师",
                        "5k-7k",
                        ""),
                List.of(new ResumeContent.Education(
                        "南京工业大学浦江学院",
                        "本科",
                        "软件工程",
                        "计算机与通信工程学院",
                        "南京",
                        "2024.09 - 2028.07",
                        List.of("核心课程：数据结构、算法、数据库、操作系统、计算机网络、Java、Web 开发",
                                "专业技能：Spring Boot、MySQL、Redis，具备大模型应用实践"))),
                List.of(new ResumeContent.Experience(
                        "优课达（杭州）网络有限公司",
                        "java实习生",
                        "杭州",
                        "2026.07 - 2026.08",
                        List.of("参与 Spring Boot 多通道 AI Agent 后端与接口联调",
                                "Function Calling / Tool 接入外部服务",
                                "微信与桌面端消息处理、流式响应",
                                "Redis 会话管理与第三方接口调用"),
                        "技术研发部")),
                List.of(),
                List.of(
                        new ResumeContent.Project(
                                "多通道 AI Agent 平台（微信 + 桌面）",
                                "2026.05 - 2026.07",
                                List.of("Master Agent 编排，统一调度聊天、出行、文化等能力",
                                        "Function Calling 与 MCP 将外部服务封装为 Tool",
                                        "打车/点餐 Workflow 状态机，避免模型自由决策跑偏",
                                        "Redis 短期记忆 + 向量召回，微信与桌面双端流式回复")),
                        new ResumeContent.Project(
                                "拼团营销交易系统",
                                "2026.02 - 2026.05",
                                List.of("DDD 分层：API / 应用 / 领域 / 基础设施",
                                        "营销试算策略树：直减、满减、折扣",
                                        "拼团锁单责任链校验与订单号幂等",
                                        "支付结算、成团通知与定时失败补偿"))),
                List.of("redis", "spring", "mysql", "mybatis", "springboot",
                        "熟悉 Cursor、Claude Code、Codex"),
                List.of("JLPT N3"),
                List.of("普通话", "粤语", "湖北话", "日语"),
                List.of("滑板", "台球", "乒乓球", "羽毛球", "篮球"),
                List.of("2026-2027学年 三等奖学金"));
    }

    private static ResumeContent printedStyleResume() {
        return new ResumeContent(
                new ResumeContent.Basics(
                        "柯政",
                        "13516567785",
                        "2762708469@qq.com",
                        "南京",
                        "Java后端工程师 | 南京 | 期望薪资: 6k-8k",
                        "具备扎实的 Java 后端基础（Spring Boot、Redis、MySQL），专注 AI 应用开发（LLM、Agent、RAG）。",
                        "kz08469",
                        "Java后端工程师",
                        "6k-8k",
                        "男 | 19 | 汉 | 群众"),
                List.of(new ResumeContent.Education(
                        "南京工业大学浦江学院",
                        "本科",
                        "软件工程",
                        "计算机与通信工程学院",
                        "南京",
                        "2024.09 - 2028.07",
                        List.of("核心课程：Java 程序设计、数据结构", "专业技能：Java 后端、Spring Boot"))),
                List.of(new ResumeContent.Experience(
                        "优课达 (杭州) 网络有限公司",
                        "Java 实习生",
                        "杭州",
                        "2026.07 - 2026.08",
                        List.of("参与多通道 AI Agent 项目后端实现", "Function Calling / Tool 与微信、桌面接入"),
                        "技术研发部")),
                List.of(),
                List.of(
                        new ResumeContent.Project(
                                "多通道 AI Agent 平台（微信 + 桌面）",
                                "2026.05 - 2026.07",
                                List.of("Master Agent 编排、Function Calling、MCP 工具接入")),
                        new ResumeContent.Project(
                                "团购营销交易系统",
                                "2026.02 - 2026.05",
                                List.of("DDD 分层与营销策略、责任链校验"))),
                List.of("redis", "spring", "mysql", "mybatis", "springboot"),
                List.of("JLPT N3"),
                List.of("普通话", "粤语", "日语"),
                List.of("滑板", "台球"),
                List.of("校级奖学金"));
    }

    private static boolean startsWithPdfMagic(byte[] pdf) {
        String head = new String(pdf, 0, Math.min(4, pdf.length), StandardCharsets.US_ASCII);
        return "%PDF".equals(head);
    }
}
