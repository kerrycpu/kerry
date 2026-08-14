package com.example.demo.agent.skill.resume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResumeIntent}：动作词与粘贴正文识别。
 */
class ResumeIntentTest {

    @Test
    void looksLikeResumeRequest_actionVerbs() {
        assertTrue(ResumeIntent.looksLikeResumeRequest("帮我做一页简历"));
        assertTrue(ResumeIntent.looksLikeResumeRequest("帮我生成一页版的简历"));
        assertFalse(ResumeIntent.looksLikeResumeRequest("我的简历怎么样"));
        assertFalse(ResumeIntent.looksLikeResumeRequest("帮我叫车"));
    }

    @Test
    void looksLikePastedResume_prefersExplicitMarker() {
        String pasted = "帮我生成一页版的简历，这是简历内容：柯政\n"
                + "13516567785  2762708469@qq.com  南京\n"
                + "教育经历\n南京工业大学\n项目经历\n拼团营销";
        assertTrue(ResumeIntent.looksLikePastedResume(pasted));
        assertTrue(ResumeIntent.looksLikeResumeRequest(pasted));
    }

    @Test
    void looksLikePastedResume_longBodyWithSections() {
        String body = "柯政 Java 后端\n个人总结\n具备后端开发基础，熟悉 Spring Boot。\n".repeat(12)
                + "教育经历\n南京工业大学浦江学院\n实习经历\n优课达\n项目经历\nAI Agent";
        assertTrue(ResumeIntent.looksLikePastedResume(body));
        assertTrue(ResumeIntent.looksLikeResumeRequest(body));
    }

    @Test
    void looksLikePastedResume_shortCaptionIsNotBody() {
        assertFalse(ResumeIntent.looksLikePastedResume("帮我压成一页简历"));
        assertTrue(ResumeIntent.looksLikeResumeRequest("帮我压成一页简历"));
    }
}
