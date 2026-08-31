package com.example.demo.service.resume;

import java.util.ArrayList;
import java.util.List;

/**
 * 按用户指令做确定性修订：不依赖模型是否听话。
 *
 * <p>例如「专业技能里删掉语言」会清空 {@code languages} 并去掉技能里的语言行；
 * 项目 bullets 里的技术栈/简介会提升为独立字段，供模板用不同样式渲染。</p>
 */
public final class ResumeContentGuards {

    private ResumeContentGuards() {
    }

    /**
     * 规范化内容并执行可识别的删除类指令。
     *
     * @param content     抽取结果；null 原样返回
     * @param instruction 用户本轮指令；可为 null
     * @return 处理后的内容
     */
    public static ResumeContent apply(ResumeContent content, String instruction) {
        if (content == null) {
            return null;
        }
        boolean dropLanguages = wantsDropLanguages(instruction);
        List<String> skills = new ArrayList<>();
        for (String skill : ResumePdfRenderer.expandSkillLines(content.skills())) {
            if (ResumeProjectLayout.isLanguageSkillLine(skill)) {
                continue;
            }
            skills.add(skill);
        }
        List<String> languages = dropLanguages ? List.of() : content.languages();
        List<ResumeContent.Project> projects = new ArrayList<>();
        for (ResumeContent.Project project : content.projects()) {
            ResumeProjectLayout.Blocks blocks = ResumeProjectLayout.split(project);
            projects.add(new ResumeContent.Project(
                    project.name(), project.time(), blocks.summary(), blocks.techStack(), blocks.bullets()));
        }
        return new ResumeContent(
                content.basics(),
                content.education(),
                content.internships(),
                content.experience(),
                projects,
                skills,
                content.certificates(),
                languages,
                content.hobbies(),
                content.awards());
    }

    /**
     * 指令是否要求从专业技能中去掉语言。
     *
     * @param instruction 用户指令
     * @return 明确要删语言时 true
     */
    static boolean wantsDropLanguages(String instruction) {
        if (instruction == null || instruction.isBlank()) {
            return false;
        }
        if (!instruction.contains("语言")) {
            return false;
        }
        return instruction.contains("删") || instruction.contains("去掉") || instruction.contains("不要")
                || instruction.contains("移除");
    }
}
