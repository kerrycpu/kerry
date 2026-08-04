package com.example.demo.agent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * 主 H2 数据源对应的 {@link JdbcTemplate}。
 *
 * <p>注册 {@code longTermJdbcTemplate} 后，Spring Boot 会因
 * {@code @ConditionalOnMissingBean(JdbcOperations)} 跳过默认 JdbcTemplate 自动配置；
 * 此处显式声明 {@code @Primary}，避免 {@link com.example.demo.agent.memory.h2.TraceStore}
 * 误注入 PostgreSQL 模板。</p>
 */
@Configuration
public class JdbcTemplateConfiguration {

    /**
     * @param dataSource Spring Boot 自动配置的主 H2 数据源
     * @return 主库 JDBC 模板
     */
    @Bean
    @Primary
    public JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }
}
