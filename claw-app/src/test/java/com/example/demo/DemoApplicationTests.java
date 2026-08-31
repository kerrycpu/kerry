package com.example.demo;

import com.example.demo.agent.memory.conversation.ConversationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Spring Boot 应用上下文加载测试。
 */
@SpringBootTest
@TestPropertySource(properties = {
        // 避免与运行中的文件库 ./data/chatdb 抢锁；其余配置仍走主 application.properties
        "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1",
        "spring.autoconfigure.exclude=org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
        // 单测不连 PostgreSQL；定时任务/长期记忆 Bean 一并关闭
        "agent.memory.long-term.enabled=false"
})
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
