package com.example.demo.service.drawio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MermaidFromDescriptionTest {

    @Test
    void parsesArrowSeparatedSteps() {
        String mermaid = MermaidFromDescription.toFlowchart(
                "打开登录页→输入账号密码→校验→跳转首页");
        assertNotNull(mermaid);
        assertTrue(mermaid.startsWith("flowchart TD"));
        assertTrue(mermaid.contains("打开登录页"));
        assertTrue(mermaid.contains("跳转首页"));
    }

    @Test
    void tooFewSteps_returnsNull() {
        assertNull(MermaidFromDescription.toFlowchart("只有一步"));
    }
}
