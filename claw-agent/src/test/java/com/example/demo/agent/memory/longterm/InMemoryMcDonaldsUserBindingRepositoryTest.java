package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.memory.McDonaldsUserBinding;
import com.example.demo.agent.memory.McDonaldsUserBindingStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryMcDonaldsUserBindingRepositoryTest {

    @Test
    void storeDelegatesToRepository() {
        InMemoryMcDonaldsUserBindingRepository repository = new InMemoryMcDonaldsUserBindingRepository();
        McDonaldsUserBindingStore store = new McDonaldsUserBindingStore(repository);

        store.save("u1", "13812345678", "token-xyz");
        assertTrue(store.isBound("u1"));
        assertEquals("token-xyz", store.get("u1").orElseThrow().mcpToken());

        store.clear("u1");
        assertFalse(store.isBound("u1"));
    }
}
