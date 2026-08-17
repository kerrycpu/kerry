package com.example.demo.service.culture;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class PgCultureGraphStoreTest {

    @Test
    void initSchemaFailureDoesNotThrowAndMarksUnavailable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doThrow(new DataAccessResourceFailureException("down")).when(jdbc).execute(anyString());
        PgCultureGraphStore store = new PgCultureGraphStore(jdbc);

        assertDoesNotThrow(store::initSchema);
        assertFalse(store.isAvailable());
    }

    @Test
    void listQueriesReturnEmptyWhenPostgresIsDown() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PgCultureGraphStore store = new PgCultureGraphStore(jdbc);
        store.initSchema();
        doThrow(new DataAccessResourceFailureException("down"))
                .when(jdbc).query(anyString(), any(RowMapper.class));

        assertTrue(store.listNodes().isEmpty());
        assertTrue(store.listEdges().isEmpty());
        assertFalse(store.isAvailable());
    }

    @Test
    void unavailableServiceRejectsView() {
        CultureGraphService graph = new CultureGraphService(new InMemoryCultureGraphStore(), false);
        assertThrows(CultureGraphUnavailableException.class, () -> graph.view(null, null, null));
    }
}
