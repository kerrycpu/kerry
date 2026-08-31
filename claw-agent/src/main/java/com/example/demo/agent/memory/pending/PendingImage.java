package com.example.demo.agent.memory.pending;

import java.util.UUID;

/**
 * 暂存图片记录，含视觉描述与到达顺序。
 *
 * @param id              唯一标识
 * @param sequence        到达顺序编号（从 1 起）
 * @param visualDesc      视觉模型生成的描述
 * @param createdAtMillis 创建时间戳（毫秒）
 */
public record PendingImage(
        UUID id, int sequence, String visualDesc, long createdAtMillis) {}
