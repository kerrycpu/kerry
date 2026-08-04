package com.example.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot 启动入口。
 *
 * <p>{@code @SpringBootApplication} 触发自动配置、组件扫描和 Tomcat 启动，
 * 扫描范围从 {@code com.example.demo} 包开始。</p>
 * <p>对话短期记忆依赖 Redis；Trace 链路仍使用 H2 文件库。</p>
 */
@SpringBootApplication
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
