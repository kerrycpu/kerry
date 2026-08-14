package com.example.demo.service.resume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeContentParser} 解析与校验测试。
 */
class ResumeContentParserTest {

    @Test
    void parse_missingBasicsName_returnsEmpty() {
        assertTrue(ResumeContentParser.parse("{}").isEmpty());
    }

    @Test
    void parse_blankName_returnsEmpty() {
        assertTrue(ResumeContentParser.parse("""
                {"basics":{"name":"","phone":"","email":"","city":"","tagline":"","summary":""},
                 "education":[],"internships":[],"experience":[],"projects":[],"skills":[]}
                """).isEmpty());
    }

    @Test
    void parse_badJson_returnsEmpty() {
        assertTrue(ResumeContentParser.parse("{not-json").isEmpty());
        assertTrue(ResumeContentParser.parse(null).isEmpty());
        assertTrue(ResumeContentParser.parse("   ").isEmpty());
    }

    @Test
    void parse_validSample_readsName() {
        assertEquals("张三", ResumeContentParser.parse("""
                {"basics":{"name":"张三","phone":"","email":"","city":"","summary":""},
                 "education":[],"experience":[],"projects":[],"skills":[]}
                """).orElseThrow().basics().name());
    }

    @Test
    void parse_missingOptionalFields_defaultsEmpty() {
        ResumeContent content = ResumeContentParser.parse("""
                {"basics":{"name":"张三","phone":"","email":"","city":"","summary":""},
                 "education":[],"experience":[],"projects":[],"skills":[]}
                """).orElseThrow();
        assertTrue(content.internships().isEmpty());
        assertTrue(content.certificates().isEmpty());
        assertEquals("", content.basics().tagline());
    }

    @Test
    void toJson_roundTrip_preservesName() {
        ResumeContent content = ResumeContentParser.parse("""
                {"basics":{"name":"李四","phone":"1","email":"a@b.c","city":"武汉","tagline":"在读 | 武汉 | Java","summary":"后端"},
                 "education":[{"school":"某某大学","degree":"本科","major":"CS","college":"计院","city":"武汉","time":"2018-2022","bullets":["课程"]}],
                 "internships":[{"company":"优课达","title":"Java实习生","location":"杭州","time":"2026.07","bullets":["做Agent"]}],
                 "experience":[],
                 "projects":[{"name":"项目A","time":"2023","bullets":["上线"]}],
                 "skills":["Java","Spring"],
                 "certificates":["JLPT N3"],
                 "languages":["普通话"],
                 "hobbies":["滑板"],
                 "awards":["奖学金"]}
                """).orElseThrow();

        String json = ResumeContentParser.toJson(content);
        ResumeContent again = ResumeContentParser.parse(json).orElseThrow();

        assertEquals("李四", again.basics().name());
        assertEquals("武汉", again.basics().city());
        assertEquals("在读 | 武汉 | Java", again.basics().tagline());
        assertEquals(1, again.education().size());
        assertEquals("某某大学", again.education().get(0).school());
        assertEquals("计院", again.education().get(0).college());
        assertEquals(1, again.internships().size());
        assertEquals("优课达", again.internships().get(0).company());
        assertTrue(again.experience().isEmpty());
        assertEquals(1, again.projects().size());
        assertEquals(2, again.skills().size());
        assertEquals("JLPT N3", again.certificates().get(0));
        assertEquals("奖学金", again.awards().get(0));
    }

    @Test
    void parse_numericPhone_coercesToString() {
        ResumeContent content = ResumeContentParser.parse("""
                {"basics":{"name":"柯政","phone":13516567785,"email":"2762708469@qq.com","city":"南京",
                  "wechat":"kz08469","salary":"6k-8k","tagline":"","summary":""},
                 "education":[],"internships":[],"experience":[],"projects":[],"skills":[]}
                """).orElseThrow();
        assertEquals("13516567785", content.basics().phone());
        assertEquals("kz08469", content.basics().wechat());
        assertEquals("6k-8k", content.basics().salary());
    }
}
