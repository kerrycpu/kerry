package com.example.demo.service.resume;

import java.util.ArrayList;
import java.util.List;

/**
 * 将简历内容收紧到一页：缩短个人总结、限制每段经历的要点条数。
 *
 * <p>在模板紧凑版式仍超页时由 Workflow 调用，不依赖模型再改一次。</p>
 */
public final class ResumeOnePageFitter {

    static final int MAX_SUMMARY_CHARS = 140;
    static final int MAX_ITEM_BULLETS = 3;
    static final int MAX_EDU_BULLETS = 2;

    private ResumeOnePageFitter() {
    }

    /**
     * 生成更短的一页内容，保留栏目与关键数字。
     *
     * @param content 原始结构化内容
     * @return 收紧后的内容；null 时原样返回
     */
    public static ResumeContent tighten(ResumeContent content) {
        if (content == null || content.basics() == null) {
            return content;
        }
        ResumeContent.Basics b = content.basics();
        ResumeContent.Basics clipped = new ResumeContent.Basics(
                b.name(), b.phone(), b.email(), b.city(), b.tagline(),
                clipSummary(b.summary()),
                b.wechat(), b.targetRole(), b.salary(), b.personal());
        return new ResumeContent(
                clipped,
                limitEducation(content.education()),
                limitExperience(content.internships()),
                limitExperience(content.experience()),
                limitProjects(content.projects()),
                content.skills(),
                content.certificates(),
                content.languages(),
                content.hobbies(),
                content.awards());
    }

    static String clipSummary(String summary) {
        if (summary == null || summary.isBlank() || summary.length() <= MAX_SUMMARY_CHARS) {
            return summary == null ? "" : summary;
        }
        String firstPara = summary.split("\\n+", 2)[0].trim();
        if (firstPara.length() <= MAX_SUMMARY_CHARS && !firstPara.isBlank()) {
            return firstPara;
        }
        String cut = summary.substring(0, MAX_SUMMARY_CHARS).trim();
        int period = Math.max(cut.lastIndexOf('。'), cut.lastIndexOf('.'));
        if (period >= 40) {
            return cut.substring(0, period + 1);
        }
        return cut;
    }

    private static List<ResumeContent.Education> limitEducation(List<ResumeContent.Education> items) {
        List<ResumeContent.Education> out = new ArrayList<>();
        for (ResumeContent.Education item : items) {
            out.add(new ResumeContent.Education(
                    item.school(), item.degree(), item.major(), item.college(),
                    item.city(), item.time(), limit(item.bullets(), MAX_EDU_BULLETS)));
        }
        return out;
    }

    private static List<ResumeContent.Experience> limitExperience(List<ResumeContent.Experience> items) {
        List<ResumeContent.Experience> out = new ArrayList<>();
        for (ResumeContent.Experience item : items) {
            out.add(new ResumeContent.Experience(
                    item.company(), item.title(), item.location(), item.time(),
                    limit(item.bullets(), MAX_ITEM_BULLETS), item.department()));
        }
        return out;
    }

    private static List<ResumeContent.Project> limitProjects(List<ResumeContent.Project> items) {
        List<ResumeContent.Project> out = new ArrayList<>();
        for (ResumeContent.Project item : items) {
            out.add(new ResumeContent.Project(
                    item.name(), item.time(), limit(item.bullets(), MAX_ITEM_BULLETS)));
        }
        return out;
    }

    private static List<String> limit(List<String> bullets, int max) {
        if (bullets == null || bullets.size() <= max) {
            return bullets == null ? List.of() : bullets;
        }
        return bullets.subList(0, max);
    }
}
