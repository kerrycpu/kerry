package com.example.demo.agent.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 长期记忆 PostgreSQL 数据源（与 H2 Trace、Redis 短期记忆分离）。
 *
 * <p>PostgreSQL 连接池不注册为 {@link org.springframework.context.annotation.Bean} DataSource；
 * 主 H2 {@link JdbcTemplate} 由 {@link JdbcTemplateConfiguration} 显式声明为 {@code @Primary}。</p>
 */
@Configuration
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class LongTermMemoryConfiguration {

    /**
     * @param jdbcUrl  PostgreSQL JDBC URL
     * @param username 数据库用户名
     * @param password 数据库密码
     * @return 长期记忆专用 JDBC 模板（内部持有 PG 连接池，不暴露 DataSource Bean）
     */
    @Bean("longTermJdbcTemplate")
    public JdbcTemplate longTermJdbcTemplate(
            @org.springframework.beans.factory.annotation.Value("${agent.memory.long-term.jdbc-url}") String jdbcUrl,
            @org.springframework.beans.factory.annotation.Value("${agent.memory.long-term.username:postgres}") String username,
            @org.springframework.beans.factory.annotation.Value("${agent.memory.long-term.password:}") String password) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(jdbcUrl);
        ds.setUsername(username);
        ds.setPassword(password);
        ds.setMaximumPoolSize(5);
        ds.setPoolName("long-term-memory");
        return new JdbcTemplate(ds);
    }
}
