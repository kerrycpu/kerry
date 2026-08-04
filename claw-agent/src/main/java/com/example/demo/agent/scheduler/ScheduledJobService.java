package com.example.demo.agent.scheduler;

import com.example.demo.agent.tool.ToolRegistry;
import com.example.demo.agent.outbound.IlinkClientProvider;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 定时任务核心业务逻辑。
 *
 * <p>负责创建/确认/列表/删除/重试，以及执行触发、失败兜底、ScheduledFuture 生命周期管理。</p>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "agent.memory.long-term.enabled", havingValue = "true")
public class ScheduledJobService {

    private static final int MAX_JOBS_PER_USER = 10;
    private static final int MAX_FAILURES_BEFORE_DISABLE = 3;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ScheduledJobStore store;
    private final TaskScheduler scheduler;
    private final Executor messageExecutor;
    private final ObjectProvider<ToolRegistry> toolRegistryProvider;
    private final IlinkClientProvider ilinkClientProvider;
    private final int maxJobsPerUser;

    /** jobId → ScheduledFuture，用于取消和防泄漏 */
    private final Map<Long, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();
    /** 执行锁，防止同一任务并发 */
    private final Map<Long, AtomicBoolean> executionLocks = new ConcurrentHashMap<>();
    /** userId → 待确认任务 */
    private final Map<String, PendingJob> pendingConfirmations = new ConcurrentHashMap<>();

    /**
     * @param store                任务持久化
     * @param scheduler            Spring 任务调度器
     * @param messageExecutor      消息执行线程池
     * @param toolRegistryProvider 工具注册表（延迟获取，打破与 ScheduleTaskTool 的构造环）
     * @param ilinkClientProvider iLink 客户端提供者
     * @param maxJobsPerUser       每用户任务上限
     */
    public ScheduledJobService(
            ScheduledJobStore store,
            @Qualifier("agentTaskScheduler") TaskScheduler scheduler,
            @Qualifier("messageTaskExecutor") Executor messageExecutor,
            ObjectProvider<ToolRegistry> toolRegistryProvider,
            IlinkClientProvider ilinkClientProvider,
            @Value("${agent.scheduler.jobs.max-per-user:10}") int maxJobsPerUser) {
        this.store = store;
        this.scheduler = scheduler;
        this.messageExecutor = messageExecutor;
        this.toolRegistryProvider = toolRegistryProvider;
        this.ilinkClientProvider = ilinkClientProvider;
        this.maxJobsPerUser = maxJobsPerUser;
    }

    // ──────────── 创建与确认 ────────────

    /**
     * 创建待确认任务（不入库）。
     */
    public String create(String userId, String cronExpr, String toolName,
                         String toolInput, String description, String jobType) {
        // 已有待确认任务时，直接返回确认提示，不重复创建
        PendingJob existing = pendingConfirmations.get(userId);
        if (existing != null) {
            String timeDesc = "ONCE".equals(existing.jobType)
                    ? parseOnceTime(existing.cronExpr) : cronToHuman(existing.cronExpr);
            return "请确认：创建定时任务「" + nvl(existing.description, "未命名") + "」："
                    + timeDesc + " 执行 " + formatToolDetail(existing.toolName, existing.toolInput)
                    + "\n回复「确认」创建，回复「取消」放弃。";
        }
        if (store.countByUserId(userId) >= maxJobsPerUser) {
            return "错误：最多创建 " + maxJobsPerUser + " 个定时任务，已达上限。请先删除旧任务。";
        }

        String effectiveCron = cronExpr;
        if ("RECURRING".equals(jobType)) {
            if (cronExpr == null || cronExpr.isBlank()) {
                return "错误：重复任务需要 cron_expr 参数";
            }
            // 统一补秒，支持 5 字段或 6 字段
            String normalized = cronExpr.trim();
            String[] parts = normalized.split("\\s+");
            if (parts.length == 5) { normalized = "0 " + normalized; effectiveCron = normalized; }
            else if (parts.length != 6) return "错误：cron 表达式格式错误，需要 5 或 6 个字段";
            try {
                CronExpression.parse(normalized);
            } catch (Exception e) {
                return "错误：cron 表达式非法 — " + e.getMessage();
            }
        } else if ("ONCE".equals(jobType)) {
            if (cronExpr == null || cronExpr.isBlank()) {
                return "错误：一次性任务需要 cron_expr 参数（如「明天下午3点」由 LLM 换算为实际时间）";
            }
            // 校验 ONCE cron 格式：必须是 4/5/6 字段且可解析
            String[] onceParts = cronExpr.trim().split("\\s+");
            if (onceParts.length < 4 || onceParts.length > 6) {
                return "错误：一次性任务 cron 格式错误，需 4 字段（分 时 日 月），当前 " + onceParts.length + " 字段";
            }
            if (parseOnceTimestamp(cronExpr.trim()) == null) {
                return "错误：一次性任务时间无法解析：" + cronExpr + "，请检查字段是否合法数字";
            }
        } else {
            return "错误：job_type 必须是 RECURRING 或 ONCE";
        }

        PendingJob pending = new PendingJob(userId,
                effectiveCron, toolName, toolInput,
                description, jobType);
        pendingConfirmations.put(userId, pending);

        String timeDesc = "ONCE".equals(jobType) ? parseOnceTime(effectiveCron) : cronToHuman(effectiveCron);
        return "确认创建定时任务「" + nvl(description, "未命名") + "」："
                + timeDesc + " 执行 " + formatToolDetail(toolName, toolInput)
                + "\n回复「确认」创建，回复「取消」放弃。";
    }

    /**
     * 确认创建（写入 DB + 注册调度器）。
     */
    public String confirm(String userId) {
        PendingJob pending = pendingConfirmations.get(userId);
        if (pending == null) {
            return "没有待确认的定时任务。请先说「每天早上8点报天气」来创建。\n"
                    + "（提示：如果刚重启过，之前的待确认已失效，需重新创建。）";
        }

        Timestamp fireAt = null;
        if ("ONCE".equals(pending.jobType)) {
            fireAt = parseOnceTimestamp(pending.cronExpr);
            if (fireAt == null) return "错误：无法解析一次性任务时间：" + pending.cronExpr;
        }

        String cronToSave = pending.cronExpr;
        if ("RECURRING".equals(pending.jobType) && cronToSave != null) {
            // 兜底：旧待确认的 cron 可能还是 5 字段
            String[] parts = cronToSave.trim().split("\\s+");
            if (parts.length == 5) cronToSave = "0 " + cronToSave.trim();
        }
        ScheduledJob job = new ScheduledJob(null, userId,
                "ONCE".equals(pending.jobType) ? null : cronToSave,
                fireAt,
                pending.toolName, pending.toolInput,
                pending.description, pending.jobType,
                true, null, null, 0, null);

        ScheduledJob saved = store.insert(job);
        registerJob(saved);
        pendingConfirmations.remove(userId);  // DB 写入成功后才移除
        log.info("定时任务已创建: id={} userId={} desc={}", saved.id(), userId, saved.description());

        return "✅ 已创建定时任务「" + nvl(saved.description(), "未命名") + "」"
                + (saved.isRecurring() ? "，" + cronToHuman(saved.cronExpr()) + " 推送。"
                : "，" + formatFireAt(saved.fireAt()) + " 推送。");
    }

    /** 取消待确认 */
    public void cancelPending(String userId) {
        pendingConfirmations.remove(userId);
    }

    /** 是否有待确认 */
    public boolean hasPending(String userId) {
        return pendingConfirmations.containsKey(userId);
    }

    // ──────────── 调度注册 ────────────

    void registerJob(ScheduledJob job) {
        if (job.isRecurring()) {
            CronTrigger trigger = new CronTrigger(job.cronExpr(), ZONE);
            ScheduledFuture<?> future = scheduler.schedule(() -> fire(job.id()), trigger);
            futures.put(job.id(), future);
            log.info("注册重复任务: id={} cron={}", job.id(), job.cronExpr());
        } else {
            Instant fireAt = job.fireAt().toInstant();
            if (fireAt.isAfter(Instant.now())) {
                ScheduledFuture<?> future = scheduler.schedule(() -> fire(job.id()),
                        Date.from(fireAt));
                futures.put(job.id(), future);
                log.info("注册一次性任务: id={} fireAt={}", job.id(), fireAt);
            } else {
                // 已过期的一次性任务立即执行
                log.info("一次性任务已过期，立即执行: id={}", job.id());
                executeAsync(job);
            }
        }
    }

    void unregisterJob(Long jobId) {
        ScheduledFuture<?> future = futures.remove(jobId);
        if (future != null) future.cancel(false);
    }

    // ──────────── 触发与执行 ────────────

    /** TaskScheduler 回调入口 */
    private void fire(Long jobId) {
        ScheduledJob job = store.findById(jobId);
        if (job == null || !job.enabled()) {
            futures.remove(jobId);
            return;
        }
        executeAsync(job);
    }

    /** 异步执行（提交到 messageExecutor，立即返回） */
    void executeAsync(ScheduledJob job) {
        messageExecutor.execute(() -> executeWithLock(job));
    }

    private void executeWithLock(ScheduledJob job) {
        AtomicBoolean lock = executionLocks.computeIfAbsent(job.id(),
                k -> new AtomicBoolean(false));
        if (!lock.compareAndSet(false, true)) {
            log.warn("任务 {} 仍在执行中，跳过本轮", job.id());
            return;
        }
        try {
            doExecute(job);
        } finally {
            lock.set(false);
        }
    }

    private void doExecute(ScheduledJob job) {
        // 标记触发
        job = job.withFired(new Timestamp(System.currentTimeMillis()), false);
        store.update(job);

        ILinkClient client = ilinkClientProvider.getClient();
        if (client == null) {
            log.warn("ILinkClient 未就绪，跳过任务 {}", job.id());
            return;
        }

        try {
            String result;
            if (job.isReminder()) {
                result = job.toolInput() != null ? job.toolInput() : job.description();
            } else {
                result = toolRegistryProvider.getObject().execute(job.toolName(), job.userId(),
                        job.toolInput() != null ? job.toolInput() : "{}");
            }

            boolean success = result != null && !result.startsWith("错误");
            job = job.withFired(job.lastFiredAt(), success);
            store.update(job);

            if (success) {
                try { client.sendText(job.userId(),
                        "⏰ 「" + nvl(job.description(), "定时任务") + "」\n\n" + result);
                } catch (Exception ignored) {}
                log.info("任务执行成功: id={}", job.id());
            } else {
                handleFailure(job, client, result == null ? "执行返回空" : result);
            }
        } catch (Exception e) {
            log.warn("任务执行异常: id={} err={}", job.id(), e.getMessage());
            handleFailure(job, client, e.getMessage());
        }

        // 一次性任务执行完删除
        if (job.isOnce()) {
            unregisterJob(job.id());
            store.deleteById(job.id());
            log.info("一次性任务已删除: id={}", job.id());
        }
    }

    private void handleFailure(ScheduledJob job, ILinkClient client, String error) {
        int failures = job.consecutiveFailures() + 1;
        if (failures >= MAX_FAILURES_BEFORE_DISABLE) {
            ScheduledJob disabled = job.withAutoDisabled();
            store.update(disabled);
            unregisterJob(job.id());
            try { client.sendText(job.userId(),
                    "⚠️ 定时任务「" + nvl(job.description(), "未命名") + "」已连续失败 "
                            + failures + " 次，已自动停用。最后错误: " + truncate(error, 100)
                            + "\n回复「重试」可手动恢复。");
            } catch (Exception ignored) {}
            log.warn("任务已自动停用: id={} failures={}", job.id(), failures);
        } else {
            try { client.sendText(job.userId(),
                    "⚠️ 定时任务「" + nvl(job.description(), "") + "」执行失败（第 " + failures + " 次）: "
                            + truncate(error, 100));
            } catch (Exception ignored) {}
        }
    }

    // ──────────── 列表 / 删除 / 重试 ────────────

    public List<ScheduledJob> listByUser(String userId) {
        return store.findByUserId(userId);
    }

    public String listFormatted(String userId) {
        List<ScheduledJob> jobs = store.findByUserId(userId);
        if (jobs.isEmpty()) return "你还没有定时任务。试试说「每天早上8点报天气」。";

        StringBuilder sb = new StringBuilder("你的定时任务：\n");
        int i = 1;
        for (ScheduledJob job : jobs) {
            String statusIcon = job.enabled()
                    ? (job.consecutiveFailures() > 0 ? "⚠️" : "✅")
                    : "⏸";
            String statusText = job.enabled()
                    ? (job.consecutiveFailures() > 0 ? "失败" + job.consecutiveFailures() + "次" : "正常")
                    : "已停用";
            String time = job.isRecurring() ? cronToHuman(job.cronExpr()) : formatFireAt(job.fireAt());

            sb.append(i++).append(". ").append(statusIcon).append(" ")
                    .append("[ID:").append(job.id()).append("] ")
                    .append(nvl(job.description(), "未命名")).append(" — ")
                    .append(time).append(" — ").append(statusText).append("\n");
        }
        sb.append("回复「删除 ID」删除，" +
                "回复「重试 ID」恢复已停用任务。");
        return sb.toString();
    }

    public String delete(String userId, long id) {
        ScheduledJob job = store.findById(id);
        if (job == null || !job.userId().equals(userId)) return "错误：任务 ID=" + id + " 不存在或不属于你";
        unregisterJob(job.id());
        store.deleteById(job.id());
        return "✅ 已删除「" + nvl(job.description(), "未命名") + "」（ID=" + id + "）。";
    }

    public String retry(String userId, long id) {
        ScheduledJob job = store.findById(id);
        if (job == null || !job.userId().equals(userId)) return "错误：任务 ID=" + id + " 不存在或不属于你";
        if (job.enabled() && job.consecutiveFailures() == 0) return "该任务运行正常，无需重试。";
        ScheduledJob retried = job.withRetry();
        store.update(retried);
        registerJob(retried);
        return "✅ 已重新启用「" + nvl(job.description(), "未命名") + "」（ID=" + id + "）。";
    }

    // ──────────── 工具方法 ────────────

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 将 toolName + toolInput 格式化为用户可读的执行描述。
     * <p>例如 weather + {"city":"杭州"} → 「weather（city=杭州）」
     * <br>reminder + "记得喝水" → 「提醒：记得喝水」</p>
     */
    static String formatToolDetail(String toolName, String toolInput) {
        if (toolName == null || "reminder".equals(toolName)) {
            if (toolInput != null && !toolInput.isBlank()) {
                return "提醒：" + toolInput.trim();
            }
            return "提醒";
        }
        if (toolInput == null || toolInput.isBlank()) {
            return toolName;
        }
        String trimmed = toolInput.trim();
        if (!trimmed.startsWith("{")) {
            return toolName + "（" + trimmed + "）";
        }
        try {
            var node = JSON.readTree(trimmed);
            if (node == null || node.isNull() || node.isEmpty()) {
                return toolName;
            }
            Map<String, String> flat = new LinkedHashMap<>();
            for (var entry : node.properties()) {
                String key = entry.getKey();
                var value = entry.getValue();
                if (value != null && !value.isNull()) {
                    flat.put(key, value.asText());
                }
            }
            if (flat.isEmpty()) return toolName;
            StringBuilder sb = new StringBuilder(toolName).append("（");
            boolean first = true;
            for (var e : flat.entrySet()) {
                if (!first) sb.append(", ");
                sb.append(e.getKey()).append("=").append(e.getValue());
                first = false;
            }
            sb.append("）");
            return sb.toString();
        } catch (Exception e) {
            return toolName + "（" + trimmed + "）";
        }
    }

    private static String nvl(String s, String defaultVal) {
        return s == null || s.isBlank() ? defaultVal : s.trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "null";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    static String cronToHuman(String cronExpr) {
        if (cronExpr == null) return "未知时间";
        // 已补秒的 6 字段: sec min hour day month dow
        String[] parts = cronExpr.trim().split("\\s+");
        if (parts.length < 6) return cronExpr;
        String min = parts[1], hour = parts[2], dom = parts[3], dow = parts[5];

        if ("*".equals(dom) && !"*".equals(dow)) {
            String dowName = switch (dow) {
                case "1" -> "每周一"; case "2" -> "每周二"; case "3" -> "每周三";
                case "4" -> "每周四"; case "5" -> "每周五"; case "6" -> "每周六";
                case "0", "7" -> "每周日"; default -> "周" + dow;
            };
            return dowName + " " + hour + ":" + String.format("%02d", Integer.parseInt(min));
        }
        if (!"*".equals(dom)) {
            return "每月" + dom + "日 " + hour + ":" + String.format("%02d", Integer.parseInt(min));
        }
        return "每天 " + hour + ":" + String.format("%02d", Integer.parseInt(min));
    }

    private static String parseOnceTime(String cronExpr) {
        try {
            String[] parts = cronExpr.trim().split("\\s+");
            if (parts.length >= 3) {
                return parts[2] + ":" + String.format("%02d", Integer.parseInt(parts[1]));
            }
        } catch (Exception ignored) {}
        return cronExpr;
    }

    private static Timestamp parseOnceTimestamp(String cronExpr) {
        try {
            String[] parts = cronExpr.trim().split("\\s+");
            // 支持 4 字段（分 时 日 月）或 5 字段（秒 分 时 日 月）
            int min, hour, dom, month;
            if (parts.length == 4) {
                min = Integer.parseInt(parts[0]);
                hour = Integer.parseInt(parts[1]);
                dom = Integer.parseInt(parts[2]);
                month = Integer.parseInt(parts[3]);
            } else if (parts.length == 5) {
                min = Integer.parseInt(parts[1]);
                hour = Integer.parseInt(parts[2]);
                dom = Integer.parseInt(parts[3]);
                month = Integer.parseInt(parts[4]);
            } else if (parts.length == 6) {
                min = Integer.parseInt(parts[1]);
                hour = Integer.parseInt(parts[2]);
                dom = Integer.parseInt(parts[3]);
                month = Integer.parseInt(parts[4]);
            } else {
                return null;
            }
            int year = Instant.now().atZone(ZONE).getYear();
            java.time.LocalDateTime ldt = java.time.LocalDateTime.of(year, month, dom, hour, min);
            // 如果已经过了，推到明年（处理跨年的一次性任务）
            if (ldt.atZone(ZONE).toInstant().isBefore(Instant.now())) {
                ldt = java.time.LocalDateTime.of(year + 1, month, dom, hour, min);
            }
            return Timestamp.from(ldt.atZone(ZONE).toInstant());
        } catch (Exception e) {
            log.warn("解析一次性时间失败: cronExpr={} err={}", cronExpr, e.getMessage());
        }
        return null;
    }

    private static String formatFireAt(Timestamp ts) {
        if (ts == null) return "未知时间";
        return ts.toLocalDateTime().atZone(ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm"));
    }

    // ──────────── 重启恢复 ────────────

    /**
     * 从 DB 恢复所有启用任务，检查错过补给。
     */
    public void restoreAll() {
        List<ScheduledJob> jobs = store.findAllEnabled();
        int executedNow = 0;
        for (ScheduledJob job : jobs) {
            // 修复老的 5 字段 cron（之前未补秒的遗留数据）
            ScheduledJob fixed = job;
            if (job.isRecurring() && job.cronExpr() != null) {
                String[] parts = job.cronExpr().trim().split("\\s+");
                if (parts.length == 5) {
                    fixed = new ScheduledJob(job.id(), job.userId(), "0 " + job.cronExpr().trim(),
                            job.fireAt(), job.toolName(), job.toolInput(), job.description(),
                            job.jobType(), job.enabled(), job.lastFiredAt(), job.lastSuccessAt(),
                            job.consecutiveFailures(), job.createdAt());
                    store.update(fixed);
                    log.info("修复遗留 5 字段 cron: id={} {} → {}", job.id(), job.cronExpr(), fixed.cronExpr());
                }
            }
            registerJob(fixed);
            // 检查是否错过了执行：上次触发后按 cron 应至少有一次
            if (fixed.isRecurring() && fixed.cronExpr() != null && fixed.lastFiredAt() != null) {
                try {
                    CronExpression expr = CronExpression.parse(fixed.cronExpr());
                    java.time.ZonedDateTime lastFiredZdt =
                            fixed.lastFiredAt().toInstant().atZone(ZONE);
                    java.time.ZonedDateTime nextZdt = expr.next(lastFiredZdt);
                    Instant next = nextZdt != null ? nextZdt.toInstant() : null;
                    // 如果下次执行时间已经过去（在现在之前），说明错过了
                    if (next != null && next.isBefore(Instant.now())) {
                        log.info("补执行错过的任务: id={} desc={}", fixed.id(), fixed.description());
                        executeAsync(fixed);
                        executedNow++;
                    }
                } catch (Exception e) {
                    log.warn("计算错过执行失败: id={}", job.id(), e);
                }
            } else if (fixed.isOnce() && fixed.fireAt() != null && fixed.lastFiredAt() == null) {
                // 一次性任务从未执行过且已过期 → 立即执行
                if (fixed.fireAt().toInstant().isBefore(Instant.now())) {
                    log.info("补执行已过期的一次性任务: id={}", fixed.id());
                    executeAsync(fixed);
                    executedNow++;
                }
            }
        }
        log.info("从 DB 恢复 {} 个定时任务（补执行 {} 个）", jobs.size(), executedNow);
    }

    // ──────────── 内部类型 ────────────

    record PendingJob(String userId, String cronExpr, String toolName,
                      String toolInput, String description, String jobType) {}
}
