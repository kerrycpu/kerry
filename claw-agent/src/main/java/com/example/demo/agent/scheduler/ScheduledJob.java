package com.example.demo.agent.scheduler;

import java.sql.Timestamp;

/**
 * 定时任务实体。
 *
 * @param id                  自增主键（创建时为 null）
 * @param userId              用户 ID
 * @param cronExpr            重复任务的 cron 表达式（ONCE 时为 null）
 * @param fireAt              一次性任务的触发时间戳（RECURRING 时为 null）
 * @param toolName            执行的 tool 名，或 "reminder"
 * @param toolInput           tool 入参 JSON
 * @param description         用户可见描述
 * @param jobType             RECURRING / ONCE
 * @param enabled             是否启用
 * @param lastFiredAt         最近触发时间
 * @param lastSuccessAt       最近成功时间
 * @param consecutiveFailures 连续失败次数
 * @param createdAt           创建时间
 */
public record ScheduledJob(
        Long id,
        String userId,
        String cronExpr,
        Timestamp fireAt,
        String toolName,
        String toolInput,
        String description,
        String jobType,
        boolean enabled,
        Timestamp lastFiredAt,
        Timestamp lastSuccessAt,
        int consecutiveFailures,
        Timestamp createdAt) {

    public boolean isRecurring() {
        return "RECURRING".equals(jobType);
    }

    public boolean isOnce() {
        return "ONCE".equals(jobType);
    }

    public boolean isReminder() {
        return "reminder".equals(toolName);
    }

    public ScheduledJob withEnabled(boolean enabled) {
        return new ScheduledJob(id, userId, cronExpr, fireAt, toolName, toolInput,
                description, jobType, enabled, lastFiredAt, lastSuccessAt,
                consecutiveFailures, createdAt);
    }

    public ScheduledJob withFired(Timestamp firedAt, boolean success) {
        return new ScheduledJob(id, userId, cronExpr, fireAt, toolName, toolInput,
                description, jobType, enabled, firedAt,
                success ? firedAt : lastSuccessAt,
                success ? 0 : consecutiveFailures + 1,
                createdAt);
    }

    /**
     * 连续失败达到阈值后自动禁用。
     */
    public ScheduledJob withAutoDisabled() {
        return new ScheduledJob(id, userId, cronExpr, fireAt, toolName, toolInput,
                description, jobType, false, lastFiredAt, lastSuccessAt,
                consecutiveFailures, createdAt);
    }

    public ScheduledJob withRetry() {
        return new ScheduledJob(id, userId, cronExpr, fireAt, toolName, toolInput,
                description, jobType, true, lastFiredAt, lastSuccessAt,
                0, createdAt);
    }
}
