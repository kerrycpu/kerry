package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeContentGuards}：删语言、拆出项目技术栈/简介。
 */
class ResumeContentGuardsTest {

    @Test
    void apply_dropsLanguagesWhenInstructionAsks() {
        ResumeContent source = new ResumeContent(
                new ResumeContent.Basics("柯政", "", "", "", "", "", "", "", "", ""),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of("Java：集合", "语言：普通话、粤语"),
                List.of(),
                List.of("普通话", "粤语"),
                List.of(),
                List.of());

        ResumeContent out = ResumeContentGuards.apply(source, "专业技能里面的语言还没删掉");

        assertTrue(out.languages().isEmpty());
        assertEquals(List.of("Java：集合"), out.skills());
    }

    @Test
    void apply_liftsTechStackAndIntroFromBullets() {
        ResumeContent source = new ResumeContent(
                new ResumeContent.Basics("柯政", "", "", "", "", "", "", "", "", ""),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ResumeContent.Project(
                        "Agent",
                        "2026",
                        List.of("技术栈：Spring Boot / Redis", "项目介绍：个人智能助手。", "实现 Function Calling"))),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        ResumeContent out = ResumeContentGuards.apply(source, "技术栈和简介样式区分开");
        ResumeContent.Project project = out.projects().get(0);
        assertEquals("Spring Boot / Redis", project.techStack());
        assertEquals("个人智能助手。", project.summary());
        assertEquals(List.of("实现 Function Calling"), project.bullets());
    }
}
