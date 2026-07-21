package com.example.demo.agent.tool.impl;

import com.example.demo.service.speech.voice.VoicePreferenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * VoiceListTool 音色列表查询工具测试。
 */
class VoiceListToolTest {

    private VoicePreferenceService voicePreferenceService;
    private VoiceListTool tool;

    @BeforeEach
    void setUp() {
        voicePreferenceService = mock(VoicePreferenceService.class);
        tool = new VoiceListTool(voicePreferenceService);
    }

    /**
     * 应支持音色相关询问短语。
     */
    @Test
    void supportsVoiceInquiryPhrases() {
        assertTrue(tool.supports("你现在支持什么声音回复"));
        assertTrue(tool.supports("现在支持什么声音回复"));
        assertTrue(tool.supports("有哪些音色"));
        assertTrue(tool.supports("能用什么声线语音回复"));
    }

    /**
     * 应拒绝无关消息。
     */
    @Test
    void rejectsUnrelatedMessages() {
        assertFalse(tool.supports("北京天气怎么样"));
        assertFalse(tool.supports("用童声告诉我今天星期几"));
        assertFalse(tool.supports("做个自我介绍"));
    }

    /**
     * 执行应返回格式化的音色列表。
     */
    @Test
    void executeReturnsFormattedList() {
        when(voicePreferenceService.formatList("user-1")).thenReturn("语音回复可选音色：\nxiaomei");

        String list = tool.execute("user-1", "");

        assertEquals("语音回复可选音色：\nxiaomei", list);
        verify(voicePreferenceService).formatList("user-1");
    }
}
