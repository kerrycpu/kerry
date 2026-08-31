package com.example.demo.agent.skill.resume;

import com.example.demo.agent.llm.LlmClient;
import com.example.demo.agent.llm.LlmClient.LlmResponse;
import com.example.demo.service.resume.ResumeContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@link ResumeContentExtractor} 单测：合法 JSON 与非 JSON 降级。
 */
class ResumeContentExtractorTest {

    private LlmClient llmClient;
    private ResumeContentExtractor extractor;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        extractor = new ResumeContentExtractor(llmClient);
    }

    @Test
    void extractAndCompact_validJson_parsesNameAndExperience() {
        when(llmClient.callStructured(anyString(), anyInt())).thenReturn(LlmResponse.text("""
                {
                  "basics":{"name":"张三","phone":"13800000000","email":"a@b.com","city":"武汉","tagline":"在读 | 武汉 | Java","summary":"后端"},
                  "education":[{"school":"某某大学","degree":"本科","major":"计算机","college":"计院","city":"武汉","time":"2018-2022","bullets":[]}],
                  "internships":[{"company":"某司","title":"实习生","location":"武汉","time":"2022-至今","bullets":["负责支付链路"],"department":"技术研发部"}],
                  "experience":[],
                  "projects":[],
                  "skills":["Java","Spring"],
                  "certificates":[],
                  "languages":[],
                  "hobbies":[],
                  "awards":[]
                }
                """));

        Optional<ResumeContent> result = extractor.extractAndCompact(
                "姓名张三，某司工程师，负责支付",
                "帮我压成一页简历");

        assertTrue(result.isPresent());
        ResumeContent content = result.get();
        assertEquals("张三", content.basics().name());
        assertEquals(1, content.internships().size());
        assertEquals("某司", content.internships().get(0).company());
        assertEquals("负责支付链路", content.internships().get(0).bullets().get(0));
        assertTrue(content.experience().isEmpty());
        verify(llmClient, times(1)).callStructured(anyString(), eq(ResumeContentExtractor.MAX_OUTPUT_TOKENS));
    }

    @Test
    void extractAndCompact_nonJson_returnsEmpty() {
        when(llmClient.callStructured(anyString(), anyInt())).thenReturn(LlmResponse.text("抱歉，我无法处理这份简历。"));

        Optional<ResumeContent> result = extractor.extractAndCompact(
                "随便一段文字",
                "生成一页简历");

        assertTrue(result.isEmpty());
    }

    @Test
    void extractAndCompact_truncatesLongRawText() {
        when(llmClient.callStructured(anyString(), anyInt())).thenReturn(LlmResponse.text("""
                {"basics":{"name":"张三","phone":"","email":"","city":"","summary":""},
                 "education":[],"experience":[],"projects":[],"skills":[]}
                """));
        String huge = "甲".repeat(ResumeContentExtractor.MAX_RAW_CHARS + 200);

        extractor.extractAndCompact(huge, "压成一页");

        var promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callStructured(promptCaptor.capture(), eq(ResumeContentExtractor.MAX_OUTPUT_TOKENS));
        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("已截断"));
        assertFalse(prompt.contains("甲".repeat(ResumeContentExtractor.MAX_RAW_CHARS + 1)));
        assertTrue(prompt.contains("每个项目必须带自己的 bullets"));
        assertTrue(prompt.contains("不要为了塞进一页而删除要点"));
        assertTrue(prompt.contains("教育背景"));
        assertTrue(prompt.contains("6k-8k"));
    }

    @Test
    void extractAndCompact_blankRawText_returnsEmptyWithoutLlm() {
        Optional<ResumeContent> result = extractor.extractAndCompact("  ", "压成一页");

        assertTrue(result.isEmpty());
        verifyNoInteractions(llmClient);
    }

    @Test
    void extractAndCompact_withPageImage_callsStructuredVision() {
        when(llmClient.callStructured(anyString(), anyInt(), any(byte[].class))).thenReturn(LlmResponse.text("""
                {"basics":{"name":"柯政","phone":"13516567785","email":"2762708469@qq.com","city":"南京","summary":""},
                 "education":[],"experience":[],"projects":[],"skills":[]}
                """));
        byte[] jpeg = new byte[]{1, 2, 3};

        Optional<ResumeContent> result = extractor.extractAndCompact("kz @qq.com k-k", "压成一页", jpeg);

        assertTrue(result.isPresent());
        assertEquals("柯政", result.get().basics().name());
        assertEquals("13516567785", result.get().basics().phone());
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callStructured(promptCaptor.capture(), eq(ResumeContentExtractor.MAX_OUTPUT_TOKENS), eq(jpeg));
        assertTrue(promptCaptor.getValue().contains("页面图片"));
        assertTrue(promptCaptor.getValue().contains("skills 必须按分类"));
        assertTrue(promptCaptor.getValue().contains("education.bullets 只放"));
        verify(llmClient, never()).callStructured(anyString(), anyInt());
    }
}
