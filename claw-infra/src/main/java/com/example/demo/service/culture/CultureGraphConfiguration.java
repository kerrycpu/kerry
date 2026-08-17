package com.example.demo.service.culture;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 文化关系图的 Spring 装配：有可用的 PostgreSQL 仓储则用之，否则内存库且标记不可用。
 *
 * <p>无 {@code longTermJdbcTemplate} 时不得用带种子的内存图对外冒充已配置库。</p>
 */
@Configuration
public class CultureGraphConfiguration {

    /**
     * 在长期记忆 JDBC 模板存在时注册 PostgreSQL 仓储。
     *
     * @param jdbc 长期记忆数据源上的 {@link JdbcTemplate}
     * @return PostgreSQL 文化图仓储
     */
    @Bean
    @ConditionalOnBean(name = "longTermJdbcTemplate")
    public PgCultureGraphStore pgCultureGraphStore(
            @Qualifier("longTermJdbcTemplate") JdbcTemplate jdbc) {
        return new PgCultureGraphStore(jdbc);
    }

    /**
     * 组装文化图服务：PG 初始化成功则对外可用，否则可用标志为 false。
     *
     * @param pg PostgreSQL 仓储（可能不存在）
     * @return 文化图领域服务
     */
    @Bean
    public CultureGraphService cultureGraphService(ObjectProvider<PgCultureGraphStore> pg) {
        PgCultureGraphStore store = pg.getIfAvailable();
        if (store != null && store.isAvailable()) {
            return new CultureGraphService(store, true);
        }
        return new CultureGraphService(new InMemoryCultureGraphStore(), false);
    }
}
