package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.memory.McDonaldsUserBinding;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 麦当劳绑定内存实现（长期记忆 PostgreSQL 未启用时降级）。
 */
@Repository
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "false", matchIfMissing = true)
public class InMemoryMcDonaldsUserBindingRepository implements McDonaldsUserBindingRepository {

    private final Map<String, McDonaldsUserBinding> bindings = new ConcurrentHashMap<>();

    @Override
    public Optional<McDonaldsUserBinding> findByUserId(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(bindings.get(userId));
    }

    @Override
    public void upsert(String userId, McDonaldsUserBinding binding) {
        if (userId != null && binding != null) {
            bindings.put(userId, binding);
        }
    }

    @Override
    public void delete(String userId) {
        if (userId != null) {
            bindings.remove(userId);
        }
    }
}
