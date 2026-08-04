package com.example.demo.agent.memory;

import com.example.demo.agent.memory.longterm.McDonaldsUserBindingRepository;
import com.example.demo.service.mcdonalds.McDonaldsMcpTokenSource;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * 微信用户与麦当劳账号（手机号 + MCP Token）绑定存储。
 *
 * <p>持久化至 PostgreSQL 长期记忆库（{@code mcdonalds_user_bindings} 表，与 pgvector 语义记忆分离），
 * 应用重启后仍保留绑定。长期记忆未启用时降级为进程内内存。</p>
 */
@Component
public class McDonaldsUserBindingStore implements McDonaldsMcpTokenSource {

    private final McDonaldsUserBindingRepository repository;

    /**
     * @param repository 绑定仓储（PostgreSQL 或内存降级）
     */
    public McDonaldsUserBindingStore(McDonaldsUserBindingRepository repository) {
        this.repository = repository;
    }

    /**
     * 读取绑定。
     *
     * @param userId 微信用户 ID
     * @return 绑定信息
     */
    public Optional<McDonaldsUserBinding> get(String userId) {
        return repository.findByUserId(userId);
    }

    /**
     * 保存绑定。
     *
     * @param userId   微信用户 ID
     * @param phone    手机号
     * @param mcpToken MCP Token
     */
    public void save(String userId, String phone, String mcpToken) {
        if (userId == null) {
            return;
        }
        McDonaldsUserBinding binding = new McDonaldsUserBinding(phone, mcpToken, Instant.now());
        repository.upsert(userId, binding);
    }

    /**
     * 清除绑定。
     *
     * @param userId 微信用户 ID
     */
    public void clear(String userId) {
        repository.delete(userId);
    }

    /**
     * 是否已绑定。
     *
     * @param userId 微信用户 ID
     * @return true 已绑定
     */
    public boolean isBound(String userId) {
        return get(userId)
                .map(b -> b.mcpToken() != null && !b.mcpToken().isBlank())
                .orElse(false);
    }

    /**
     * 要求已绑定，否则抛异常信息供 Tool/Skill 返回。
     *
     * @param userId 微信用户 ID
     * @return 绑定信息
     */
    public McDonaldsUserBinding require(String userId) {
        return get(userId)
                .filter(b -> b.mcpToken() != null && !b.mcpToken().isBlank())
                .orElseThrow(() -> new IllegalStateException("请先绑定麦当劳账号：说「绑定麦当劳」并按提示完成手机号与 Token 绑定。"));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> findMcpToken(String userId) {
        return get(userId)
                .map(McDonaldsUserBinding::mcpToken)
                .filter(t -> t != null && !t.isBlank());
    }
}
