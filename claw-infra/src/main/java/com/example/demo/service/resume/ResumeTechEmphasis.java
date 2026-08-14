package com.example.demo.service.resume;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 将简历正文中的技术关键词包进 {@code <strong>}，便于 PDF 用粗体字体绘制。
 *
 * <p>先匹配更长词（如 Spring Boot 优先于 Spring），ASCII 词按单词边界，
 * 避免把 JavaScript 里的 Java 单独加粗。</p>
 */
public final class ResumeTechEmphasis {

    /**
     * 常见后端 / AI 技术词，按长度在运行时再排序。
     */
    static final List<String> CATALOG = List.of(
            "Function Calling", "Tool Calling", "Spring Cloud", "Spring Boot", "SpringBoot",
            "MyBatis-Plus", "MyBatis", "Mybatis", "Master Agent", "AI Agent",
            "PostgreSQL", "Elasticsearch", "Kubernetes", "RabbitMQ", "MongoDB",
            "Claude Code", "向量数据库", "向量检索", "领域驱动", "策略模式",
            "责任链", "状态机", "策略树", "工具调用", "模型调用", "短期记忆", "长期记忆",
            "多模态", "流式响应", "Workflow", "Spring", "Redis", "MySQL", "Docker", "Kafka",
            "Nginx", "Linux", "Python", "React", "Cursor", "Codex", "Claude",
            "Agent", "Redis", "Java", "RAG", "LLM", "MCP", "DDD", "JVM", "SQL",
            "API", "SSE", "HTTP", "Git", "Vue", "Go"
    );

    private ResumeTechEmphasis() {
    }

    /**
     * 合并技能栏与内置词表，去重后按长度从长到短。
     *
     * @param extraSkills 简历 skills 字段；可为 null
     * @return 用于扫描的词表
     */
    public static List<String> termsFrom(Collection<String> extraSkills) {
        Set<String> unique = new LinkedHashSet<>();
        if (extraSkills != null) {
            for (String skill : extraSkills) {
                if (skill == null) {
                    continue;
                }
                addTerm(unique, skill.trim());
                for (String part : skill.split("[、,，/|;]+")) {
                    addTerm(unique, part.trim());
                }
            }
        }
        unique.addAll(CATALOG);
        List<String> terms = new ArrayList<>(unique);
        terms.sort(Comparator.comparingInt(String::length).reversed());
        return terms;
    }

    /**
     * 在已 HTML 转义的文本中为技术词加上 {@code <strong>}。
     *
     * @param escapedText {@link ResumePdfRenderer#pdfText(String)} 的结果
     * @param terms       {@link #termsFrom(Collection)} 的词表
     * @return 带 strong 标签的 HTML 片段
     */
    public static String highlight(String escapedText, List<String> terms) {
        if (escapedText == null || escapedText.isEmpty() || terms == null || terms.isEmpty()) {
            return escapedText == null ? "" : escapedText;
        }
        StringBuilder out = new StringBuilder(escapedText.length() + 32);
        int i = 0;
        int n = escapedText.length();
        while (i < n) {
            int matchedEnd = -1;
            String matchedSlice = null;
            for (String term : terms) {
                int end = matchAt(escapedText, i, term);
                if (end > i && end - i > (matchedEnd < 0 ? 0 : matchedEnd - i)) {
                    matchedEnd = end;
                    matchedSlice = escapedText.substring(i, end);
                }
            }
            if (matchedEnd > i) {
                out.append("<strong>").append(matchedSlice).append("</strong>");
                i = matchedEnd;
            } else {
                out.append(escapedText.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static void addTerm(Set<String> unique, String term) {
        if (term.length() < 2 || term.length() > 24) {
            return;
        }
        unique.add(term);
    }

    private static int matchAt(String text, int index, String term) {
        int end = index + term.length();
        if (end > text.length()) {
            return -1;
        }
        String slice = text.substring(index, end);
        if (isMostlyAscii(term)) {
            if (!slice.equalsIgnoreCase(term)) {
                return -1;
            }
            if (index > 0 && isAsciiTokenChar(text.charAt(index - 1))) {
                return -1;
            }
            if (end < text.length() && isAsciiTokenChar(text.charAt(end))) {
                return -1;
            }
            return end;
        }
        if (!slice.equals(term)) {
            return -1;
        }
        return end;
    }

    private static boolean isMostlyAscii(String term) {
        for (int i = 0; i < term.length(); i++) {
            if (term.charAt(i) > 127 && term.charAt(i) != ' ') {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiTokenChar(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
    }
}
