package com.example.demo;

import com.example.demo.agent.memory.ConversationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Spring Boot 应用上下文加载测试。
 */
@SpringBootTest
class DemoApplicationTests {

    @MockitoBean
    private ConversationRepository conversationRepository;

    /**
     * 验证 Spring 上下文能正常启动。
     */
    @Test
    void contextLoads() {
    }

}
