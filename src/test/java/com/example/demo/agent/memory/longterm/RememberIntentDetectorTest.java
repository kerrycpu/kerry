package com.example.demo.agent.memory.longterm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RememberIntentDetectorTest {

    @Test
    void matchesRememberPhrases() {
        assertTrue(RememberIntentDetector.matches("记住我不吃辣"));
        assertTrue(RememberIntentDetector.matches("帮我记一下我喜欢日本料理"));
        assertTrue(RememberIntentDetector.matches("请记得我住在北京"));
    }

    @Test
    void rejectsNormalMessages() {
        assertFalse(RememberIntentDetector.matches("北京天气怎么样"));
        assertFalse(RememberIntentDetector.matches(null));
        assertFalse(RememberIntentDetector.matches(""));
    }
}
