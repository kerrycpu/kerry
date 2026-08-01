package com.example.demo.agent.memory.longterm;

import com.example.demo.agent.memory.McDonaldsUserBinding;

import java.util.Optional;

/**
 * 麦当劳用户绑定持久化接口。
 */
public interface McDonaldsUserBindingRepository {

    /**
     * 读取绑定。
     *
     * @param userId 微信用户 ID
     * @return 绑定信息
     */
    Optional<McDonaldsUserBinding> findByUserId(String userId);

    /**
     * 保存或更新绑定。
     *
     * @param userId  微信用户 ID
     * @param binding 绑定信息
     */
    void upsert(String userId, McDonaldsUserBinding binding);

    /**
     * 删除绑定。
     *
     * @param userId 微信用户 ID
     */
    void delete(String userId);
}
