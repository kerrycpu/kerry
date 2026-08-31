package com.example.demo.service.resume;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 项目条目拆成简介、技术栈、成果要点，避免全部画成同一种方点列表。
 */
final class ResumeProjectLayout {

    private ResumeProjectLayout() {
    }

    /**
     * 项目排版块。
     *
     * @param summary   项目简介（无则空串）
     * @param techStack 技术栈一行（无则空串）
     * @param bullets   成果要点
     */
    record Blocks(String summary, String techStack, List<String> bullets) {}

    /**
     * 优先用结构化字段；否则从 bullets 里抽出「技术栈 / 项目介绍」前缀行。
     *
     * @param project 项目；null 时返回全空
     * @return 拆好的块
     */
    static Blocks split(ResumeContent.Project project) {
        if (project == null) {
            return new Blocks("", "", List.of());
        }
        String summary = blankToEmpty(project.summary());
        String techStack = blankToEmpty(project.techStack());
        List<String> rest = new ArrayList<>();
        if (project.bullets() != null) {
            for (String raw : project.bullets()) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String line = raw.trim();
                if (techStack.isEmpty() && isTechStackLine(line)) {
                    techStack = stripLabel(line);
                    continue;
                }
                if (summary.isEmpty() && isIntroLine(line)) {
                    summary = stripLabel(line);
                    continue;
                }
                if (isTechStackLine(line) || isIntroLine(line)) {
                    continue;
                }
                rest.add(line);
            }
        }
        return new Blocks(summary, techStack, List.copyOf(rest));
    }

    static boolean isTechStackLine(String line) {
        String t = line.trim();
        return t.startsWith("技术栈") || t.regionMatches(true, 0, "Tech", 0, 4);
    }

    static boolean isIntroLine(String line) {
        String t = line.trim();
        return t.startsWith("项目介绍") || t.startsWith("项目简介") || t.startsWith("简介：")
                || t.startsWith("简介:");
    }

    static boolean isLanguageSkillLine(String line) {
        String t = line.trim();
        return t.startsWith("语言") || t.toLowerCase(Locale.ROOT).startsWith("language");
    }

    static String stripLabel(String line) {
        int colon = line.indexOf('：');
        if (colon < 0) {
            colon = line.indexOf(':');
        }
        if (colon < 0 || colon == line.length() - 1) {
            return line.trim();
        }
        return line.substring(colon + 1).trim();
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
