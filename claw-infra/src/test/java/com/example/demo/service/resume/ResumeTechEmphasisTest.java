package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeTechEmphasis} 技术词加粗。
 */
class ResumeTechEmphasisTest {

    @Test
    void highlight_wrapsLongerPhraseFirst() {
        List<String> terms = ResumeTechEmphasis.termsFrom(List.of());
        String html = ResumeTechEmphasis.highlight("用 Spring Boot 和 Redis 做 RAG", terms);

        assertTrue(html.contains("<strong>Spring Boot</strong>"));
        assertTrue(html.contains("<strong>Redis</strong>"));
        assertTrue(html.contains("<strong>RAG</strong>"));
        assertFalse(html.contains("<strong>Spring</strong> Boot"));
    }

    @Test
    void highlight_doesNotSplitJavascript() {
        List<String> terms = ResumeTechEmphasis.termsFrom(List.of());
        String html = ResumeTechEmphasis.highlight("熟悉 JavaScript 与 Java", terms);

        assertTrue(html.contains("<strong>Java</strong>"));
        assertFalse(html.contains("<strong>Java</strong>Script"));
    }

    @Test
    void highlight_wrapsChineseArchitectureTerms() {
        List<String> terms = ResumeTechEmphasis.termsFrom(List.of());
        String html = ResumeTechEmphasis.highlight("通过责任链完成校验，使用策略模式计算优惠", terms);

        assertTrue(html.contains("<strong>责任链</strong>"));
        assertTrue(html.contains("<strong>策略模式</strong>"));
    }

    @Test
    void termsFrom_splitsSkillLine() {
        List<String> terms = ResumeTechEmphasis.termsFrom(List.of("熟悉 Cursor、Claude Code"));
        assertTrue(terms.contains("Cursor"));
        assertTrue(terms.contains("Claude Code") || terms.stream().anyMatch(t -> t.contains("Claude")));
    }
}
