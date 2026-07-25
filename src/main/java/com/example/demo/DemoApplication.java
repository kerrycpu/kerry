package com.example.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;

/**
 * Spring Boot 启动入口。
 *
 * <p>{@code @SpringBootApplication} 触发自动配置、组件扫描和 Tomcat 启动，
 * 扫描范围从 {@code com.example.demo} 包开始。</p>
 * <p>Redis 自动配置默认关闭，{@code agent.memory.backend=redis} 时由
 * {@link com.example.demo.agent.config.RedisMemoryConfiguration} 启用。</p>
 */
@SpringBootApplication(exclude = DataRedisAutoConfiguration.class)
public class DemoApplication {

    /**
     * 启动 Spring Boot 应用。
     *
     * @param args 命令行参数，传递给 Spring Boot 启动流程
     */
    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }

}
