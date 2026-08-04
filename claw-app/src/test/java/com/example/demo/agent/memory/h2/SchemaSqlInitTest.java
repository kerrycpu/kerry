package com.example.demo.agent.memory.h2;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 验证 schema.sql 可在 H2 上执行（默认模式与 PostgreSQL 兼容模式）。
 */
class SchemaSqlInitTest {

    @Test
    void schemaSql_runsOnDefaultH2Mode() {
        assertDoesNotThrow(() -> runSchema("jdbc:h2:mem:schema_default;DB_CLOSE_DELAY=-1"));
    }

    @Test
    void schemaSql_runsOnPostgresqlCompatibilityMode() {
        assertDoesNotThrow(() -> runSchema("jdbc:h2:mem:schema_pg;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
    }

    private static void runSchema(String jdbcUrl) throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource(jdbcUrl, "sa", "");
        try (Connection connection = ds.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("schema.sql"));
        }
    }
}
