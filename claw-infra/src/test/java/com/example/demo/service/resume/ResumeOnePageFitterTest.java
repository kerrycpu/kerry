package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeOnePageFitter} 收紧总结与要点条数。
 */
class ResumeOnePageFitterTest {

    @Test
    void tighten_clipsSummaryAndBullets() {
        ResumeContent source = new ResumeContent(
                new ResumeContent.Basics("柯政", "", "", "", "",
                        "第一段总结。" + "很长。".repeat(80) + "\n第二段不该保留。",
                        "", "", "", ""),
                List.of(new ResumeContent.Education(
                        "学校", "本科", "软工", "", "", "2024-2028",
                        List.of("课1", "课2", "课3"))),
                List.of(new ResumeContent.Experience(
                        "公司", "实习生", "杭州", "2026",
                        List.of("a", "b", "c", "d"), "研发")),
                List.of(),
                List.of(new ResumeContent.Project("项目", "2026", List.of("1", "2", "3", "4"))),
                List.of("Java"),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        ResumeContent tight = ResumeOnePageFitter.tighten(source);

        assertTrue(tight.basics().summary().length() <= ResumeOnePageFitter.MAX_SUMMARY_CHARS);
        assertTrue(!tight.basics().summary().contains("第二段"));
        assertEquals(2, tight.education().get(0).bullets().size());
        assertEquals(3, tight.internships().get(0).bullets().size());
        assertEquals(3, tight.projects().get(0).bullets().size());
        assertEquals("柯政", tight.basics().name());
    }
}
