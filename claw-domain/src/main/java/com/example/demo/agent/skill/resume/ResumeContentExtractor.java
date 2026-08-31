package com.example.demo.agent.skill.resume;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.service.resume.ResumeContent;
import com.example.demo.service.resume.ResumeContentParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 简历结构化抽取器：调用 LLM 将原文整理为一页目标的 {@link ResumeContent} JSON。
 *
 * <p>PDF 文本层缺数字时可附带页面图走视觉模型。解析失败或缺少姓名时返回 empty，
 * 由 Workflow 降级提示用户。</p>
 */
@Slf4j
@Component
public class ResumeContentExtractor {

    /** 送入 LLM 的原文上限，避免整份长简历触发超长思考。 */
    static final int MAX_RAW_CHARS = 8000;

    /** 结构化 JSON 输出上限（不含思考链）。 */
    static final int MAX_OUTPUT_TOKENS = 4000;

    private final LlmClient llmClient;

    /**
     * @param llmClient LLM 客户端
     */
    public ResumeContentExtractor(LlmClient llmClient) {
        this.llmClient = llmClient;
    }

    /**
     * 从原始简历文本抽取并精炼为结构化内容（目标一页）。
     *
     * @param rawText         简历原文或文件抽取文本
     * @param userInstruction 用户指令（如「压成一页」「再压缩」）
     * @return 合法内容；LLM 失败、非 JSON 或缺姓名时 empty
     */
    public Optional<ResumeContent> extractAndCompact(String rawText, String userInstruction) {
        return extractAndCompact(rawText, userInstruction, null);
    }

    /**
     * 从原文（及可选页面图）抽取并精炼为结构化内容。
     *
     * <p>部分中文简历 PDF 的文本层会丢掉 0-9，只剩字母；此时应附带页面 JPEG，
     * 让视觉模型从图中抄写电话、邮箱、日期和薪资数字。</p>
     *
     * @param rawText         简历原文或文件抽取文本；可与图片二选一
     * @param userInstruction 用户指令（如「压成一页」「再压缩」）
     * @param pageImage       简历页面 JPEG；无图时 null
     * @return 合法内容；LLM 失败、非 JSON 或缺姓名时 empty
     */
    public Optional<ResumeContent> extractAndCompact(String rawText, String userInstruction, byte[] pageImage) {
        boolean hasText = rawText != null && !rawText.isBlank();
        boolean hasImage = pageImage != null && pageImage.length > 0;
        if (!hasText && !hasImage) {
            return Optional.empty();
        }
        String instruction = userInstruction == null ? "" : userInstruction.trim();
        String source = hasText ? truncateRaw(rawText.trim()) : "（文本层为空或不可用）";
        try {
            String prompt = buildPrompt(source, instruction, hasImage);
            LlmResponse resp = hasImage
                    ? llmClient.callStructured(prompt, MAX_OUTPUT_TOKENS, pageImage)
                    : llmClient.callStructured(prompt, MAX_OUTPUT_TOKENS);
            String json = extractJson(resp == null ? null : resp.content());
            Optional<ResumeContent> parsed = ResumeContentParser.parse(json);
            if (parsed.isEmpty()) {
                log.warn("ResumeContent 抽取解析失败或缺少姓名");
            }
            return parsed;
        } catch (Exception e) {
            log.warn("ResumeContent 抽取 LLM 失败: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static String buildPrompt(String rawText, String userInstruction, boolean hasPageImage) {
        String visionRule = hasPageImage
                ? """
                - 已附带简历页面图片：电话、邮箱完整本地部分、微信号、所有日期、期望薪资里的数字必须从图中抄写
                - PDF 文本层经常丢数字（只剩 kz、k-k、--、@qq.com）；禁止根据残缺文本填写，必须以图中可见数字为准
                """
                : """
                - **原文有的字段一个都不要丢**：电话、邮箱本地部分、微信号、日期、期望薪资里的数字必须原样保留（禁止把 6k-8k 写成 k-k，禁止把邮箱写成 @qq.com）
                """;
        return """
                你是一页简历结构化助手。根据用户提供的简历原文与指令，输出**仅含 JSON**的结构化内容（不要 Markdown、不要解释）。

                核心原则：
                %s
                - 尽量保留原文用词与要点，按字段填入，不要改写成另一份经历
                - 每个项目必须带自己的 bullets，即使两段看起来重复也要原样各填一份，禁止只留项目名、要点为空
                - **不要为了塞进一页而删除要点**：实习/项目原文有几条 bullet 就填几条，可以略缩句子，禁止砍条数
                - 实习放入 internships；原文栏目叫「工作经历」则放入 experience；同一段经历不要两处各写一遍
                - skills 必须按分类各成一条（如「熟练掌握 Java…」「熟悉 Spring Boot…」），每条单独一项；「Java：」可选，禁止用顿号把多类拼成一段；禁止写「语言」条，语言只填 languages
                - 用户要求删除专业技能里的语言时：languages 必须为 []，skills 里禁止再出现语言
                - education.bullets 只放核心课程、GPA、在校奖学金；禁止写专业技能、证书、语言（证书只填 certificates，技能只填 skills）
                - 每个项目填写 techStack（一行，用 / 分隔）、summary（一两句简介）、bullets（只放成果要点）。禁止把技术栈或简介再写成 bullet
                - 用户指令若是短修改（如「再压缩」「专业技能分段」「不要重复」「删掉语言」）：若原文已是上一版 JSON，必须以该 JSON 为底稿只改指定处，禁止把技能再抄进教育栏
                - 用户指令若是短修改且原文不是 JSON：只改指定处；若用户粘贴了完整简历正文，以粘贴正文为准，禁止沿用旧文件或上一份成品
                - 所有标量字段必须是 JSON 字符串（电话不要写成数字）
                - 禁止输出思考过程或 Markdown

                - 校招实习简历栏目顺序：教育背景（证书、奖学金并入此栏）→ 专业技能 → 实习经历 → 项目经历；自我评价放最后
                - 一页由排版（字号、行距、边距）保证，不要靠删栏目或删 bullet。个人总结保留技术栈与方向，可写成一段。

                JSON 字段必须严格对齐：
                {
                  "basics": {
                    "name":"","phone":"","email":"","wechat":"","city":"",
                    "targetRole":"","salary":"","personal":"","tagline":"","summary":""
                  },
                  "education": [{"school":"","degree":"","major":"","college":"","city":"","time":"","bullets":[""]}],
                  "internships": [{"company":"","title":"","department":"","location":"","time":"","bullets":[""]}],
                  "experience": [{"company":"","title":"","department":"","location":"","time":"","bullets":[""]}],
                  "projects": [{"name":"","time":"","techStack":"","summary":"","bullets":[""]}],
                  "skills": [""],
                  "certificates": [""],
                  "languages": [""],
                  "hobbies": [""],
                  "awards": [""]
                }
                basics.name 必填；tagline 如「Java后端工程师 | 南京 | 期望薪资: 6k-8k」；personal 如「男 | 19 | 汉 | 群众」；无信息的字段用空字符串或空数组。

                用户指令：%s

                简历原文：
                %s
                """.formatted(visionRule.strip(), userInstruction, rawText);
    }

    /**
     * 截断过长原文，控制 LLM 输入体积。
     *
     * @param rawText 非空原文
     * @return 不超过 {@link #MAX_RAW_CHARS} 的文本
     */
    static String truncateRaw(String rawText) {
        if (rawText.length() <= MAX_RAW_CHARS) {
            return rawText;
        }
        return rawText.substring(0, MAX_RAW_CHARS) + "\n...(原文过长，已截断)";
    }

    private static String extractJson(String llmOutput) {
        if (llmOutput == null || llmOutput.isBlank()) {
            return "";
        }
        int start = llmOutput.indexOf('{');
        int end = llmOutput.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return llmOutput.substring(start, end + 1).trim();
        }
        return llmOutput.trim();
    }
}
