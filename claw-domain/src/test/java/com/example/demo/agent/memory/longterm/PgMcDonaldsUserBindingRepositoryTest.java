package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.memory.McDonaldsUserBinding;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class PgMcDonaldsUserBindingRepositoryTest {

    private PgMcDonaldsUserBindingRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:mcd_bind_pg;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        repository = new PgMcDonaldsUserBindingRepository(jdbc);
        repository.initTable();
    }

    @Test
    void upsertAndFind_updatesOnConflict() {
        Instant boundAt = Instant.parse("2026-07-30T06:00:00Z");
        repository.upsert("u1", new McDonaldsUserBinding("13812345678", "token-abc", boundAt));

        McDonaldsUserBinding loaded = repository.findByUserId("u1").orElseThrow();
        assertEquals("13812345678", loaded.phone());
        assertEquals("token-abc", loaded.mcpToken());

        repository.upsert("u1", new McDonaldsUserBinding("13899998888", "token-new", boundAt));
        assertEquals("token-new", repository.findByUserId("u1").orElseThrow().mcpToken());
    }

    @Test
    void delete_removesBinding() {
        repository.upsert("u1", new McDonaldsUserBinding("13812345678", "token-abc", Instant.now()));
        repository.delete("u1");
        assertTrue(repository.findByUserId("u1").isEmpty());
    }
}
