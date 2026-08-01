
# 用户定时任务系统设计

## 一、背景

用户希望 Bot 能在指定时间自动执行操作并推送结果，例如：
- 「每天早上 8 点报天气」
- 「每周五下午 5 点提醒我交周报」
- 「明天下午 3 点叫我开会」

当前项目已有 `@EnableScheduling` + `ThreadPoolTaskScheduler`（`AgentSchedulingConfig`），直接基于此构建。

---

## 二、核心需求

| 需求 | 说明 |
|------|------|
| 创建重复任务 | 用户指定时间规则和操作，Bot 确认后创建 |
| 创建一次性任务 | 到点执行一次后自动删除 |
| 查看任务列表 | 「我有哪些定时任务」→ 列出 |
| 删除任务 | 自然语言或指定序号删除 |
| 执行推送 | 到点后执行 Tool + 推送微信消息 |
| 重启恢复 | 服务重启后从 DB 恢复所有任务 |
| 失败通知 | Tool 执行失败时推送失败消息 |

## 三、规则约束

| 规则 | 值 | 原因 |
|------|-----|------|
| 每用户上限 | **10 个** | 防止滥用，资源可控 |
| 创建前需确认 | **是** | 避免误创建，与 Skill 确认流程一致 |
| 执行失败 | **推送失败通知** | 用户感知，可手动重试 |
| 一次性任务 | **执行完自动删除** | 避免残留 |
| 持久化 | **PostgreSQL** | 复用现有 `longTermJdbcTemplate` |

## 四、可调度的操作

| 类型 | 说明 | 示例 |
|------|------|------|
| 纯文本提醒 | LLM 生成提醒文字 → 推送微信 | 「该交周报了！」 |
| 查询类 Tool | weather / train_ticket / didi_ticket 等 | 调 weather tool 返回天气 → 推送微信 |
| **邮件发送** | 定时发邮件到指定邮箱 | 「每周五把周报发到 boss@xx.com」→ 调 email tool |
| （后续） | 所有 Tool | 视需要放开 |

> 限制：不下单（didi create）、不取消订单等破坏性操作。

## 五、架构设计

### 5.1 分层

```
agent/tool/impl/ScheduleTaskTool.java     ← LLM 可调用的 Tool
agent/scheduler/
├── ScheduledJob.java                     ← 任务实体
├── ScheduledJobStore.java               ← PostgreSQL CRUD
├── ScheduledJobService.java             ← 创建/删除/执行/列表/上限检查
└── ScheduledJobBootstrapper.java        ← 启动时从 DB 恢复所有任务
```

### 5.2 数据模型

```sql
CREATE TABLE IF NOT EXISTS scheduled_jobs (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             VARCHAR(128) NOT NULL,
    cron_expr           VARCHAR(64),                 -- 重复任务：秒 分 时 日 月 周（5或6字段）；一次性任务：NULL
    fire_at             TIMESTAMP,                   -- 一次性任务：触发时间戳（Asia/Shanghai）；重复任务：NULL
    tool_name           VARCHAR(64)  NOT NULL,       -- 执行的 tool，或 "reminder"
    tool_input          VARCHAR(1024),               -- tool 入参 JSON
    description         VARCHAR(256),                -- 用户可见描述
    job_type            VARCHAR(16)  NOT NULL DEFAULT 'RECURRING',  -- RECURRING / ONCE
    enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
    last_fired_at       TIMESTAMP,                   -- 最近一次触发时间
    last_success_at     TIMESTAMP,                   -- 最近一次成功时间
    consecutive_failures INT         NOT NULL DEFAULT 0,  -- 连续失败次数
    created_at          TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_sj_user ON scheduled_jobs(user_id);
```

> **一次性任务 vs 重复任务：** RECURRING 填 `cron_expr`，由 `CronTrigger` 调度；ONCE 填 `fire_at`，由 `InstantTrigger`（一次性）调度。两者互斥。
> 
> **DDL 执行方式：** 在 `ScheduledJobStore` 的 `@PostConstruct` 中执行 `CREATE TABLE IF NOT EXISTS`，不依赖外部 SQL 文件，自包含部署。

### 5.3 ScheduleTaskTool

```
name: "schedule_task"
action 枚举:
  - create : 创建任务（不入库，返回待确认）
  - confirm: 确认创建（写入 DB + 注册调度器）
  - list   : 列出用户所有任务（含状态：正常/失败N次/已停用）
  - delete : 删除指定任务
  - retry  : 手动重试失败任务（重置 consecutive_failures=0，重新启用）

create 参数:
  - cron_expr : 标准 5 字段 cron（分 时 日 月 周），如 "0 8 * * *"
  - tool_name : 执行的 tool 名，纯文本用 "reminder"
  - tool_input: tool 入参 JSON（reminder 时填提醒文字）
  - description: 一句话描述，如「早间天气」
  - job_type  : "RECURRING" 或 "ONCE"
```

### 5.4 执行流程（含完整兜底）

```
TaskScheduler 触发
    ↓
获取执行锁（防并发）
    ├── 锁失败 → 跳过（上次还没跑完）
    └── 锁成功 ↓
标记 last_fired_at = now
    ↓
异步提交到 messageTaskExecutor（不阻塞调度线程）
    ↓
执行 job:
    ├── "reminder"    → 推送文字提醒
    └── 其他 Tool     → toolRegistry.execute(toolName, userId, toolInput)
    ↓
    ├── 成功 → 更新 last_success_at, 重置 consecutive_failures = 0
    │         推送微信消息: 「⏰ {description}」+ 结果
    │
    └── 失败 → 记录 consecutive_failures += 1
               ├── < 3 次  → 推送失败通知，记录日志，下次重试
               └── >= 3 次 → 自动禁用任务 + 推送: 
                    「定时任务「{description}」已连续失败 3 次，已自动停用。
                      最后错误: {error}」
```

### 5.5 宕机恢复策略

```
服务启动
    ↓
从 DB 加载所有 enabled=true 的任务
    ↓
对每个任务:
    ├── last_fired_at == null → 首次，按 cron 正常注册
    ├── 按 cron 推算自 last_fired_at 后应有几次执行
    │   ├── 0 次（未错过）→ 正常注册
    │   ├── 1 次（错过了）→ 立即补执行 1 次，再正常注册
    │   └── > 1 次（长时间宕机）→ 只补 1 次，其余跳过
    └── 一次性任务:
        ├── 已过期且未执行 → 立即执行
        └── 已过期且已执行 → 不再恢复
```

### 5.6 防重复执行锁

```java
// 基于 ConcurrentHashMap 的内存执行锁，防止同一任务并发执行
private final Map<Long, AtomicBoolean> executionLocks = new ConcurrentHashMap<>();

public void execute(ScheduledJob job) {
    AtomicBoolean lock = executionLocks.computeIfAbsent(job.id(), k -> new AtomicBoolean(false));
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
```

### 5.7 失败处理矩阵

| 失败次数 | 动作 |
|---------|------|
| 第 1 次 | 推送通知「执行失败: {reason}」，下次继续 |
| 第 2 次 | 推送通知「再次失败: {reason}」 |
| 第 3 次 | **自动禁用任务**，推送「已连续失败 3 次，已停用。回复「重试」可手动恢复」 |
| 手动重试 | 用户可回复「重试天气任务」→ LLM 调 `schedule_task action=retry` → 重置 `consecutive_failures=0`，重新启用 |

### 5.8 启动恢复（含错过补给）

```java
@Component
public class ScheduledJobBootstrapper {
    @PostConstruct
    public void restoreJobs() {
        List<ScheduledJob> jobs = store.findAllEnabled();
        for (ScheduledJob job : jobs) {
            service.schedule(job);
            // 检查自上次执行以来是否错过了触发
            int missed = countMissedFires(job);
            if (missed > 0) {
                log.info("补执行任务: {} (错过 {} 次)", job.description(), missed);
                service.executeAsync(job); // 最多补 1 次
            }
        }
        log.info("恢复 {} 个定时任务", jobs.size());
    }
}
```

### 5.10 任务列表展示格式

```
你的定时任务：
1. ☀️ 早间天气 — 每天 08:00 — 正常
2. 🚗 下班打车提醒 — 每周五 17:00 — 正常
3. ❌ 午间新闻 — 每天 12:00 — 连续失败2次（最近: API超时）
4. ⏸ 晚安提醒 — 每天 22:00 — 已停用（失败3次自动停用）
回复「删除3」删除，回复「重试4」重试
```

### 5.9 确认流程（含暂存机制）

与 `SkillExecutor.pendingConfirmations` 一致，`ScheduledJobService` 维护一个内存暂存 Map：

```java
// userId → 待确认的 PendingJob（含完整参数）
private final Map<String, PendingJob> pendingConfirmations = new ConcurrentHashMap<>();
```

```
用户: "每天早上8点报杭州天气"
  → LLM 调用 schedule_task action=create {cron_expr, tool_name, tool_input, ...}
  → ScheduledJobService:
      1. 校验 cron 合法性（CronExpression.parse()）
      2. 校验上限（countByUser(userId) < 10）
      3. 构造 PendingJob，存入 pendingConfirmations
  → 返回: "确认创建定时任务「早间天气」：每天早上 8:00 查询杭州天气？回复「确认」或「取消」"
  
  → 用户回复「确认」
  → LLM 调用 schedule_task action=confirm
  → ScheduledJobService:
      1. 从 pendingConfirmations 取出 PendingJob
      2. 写入 DB → 获得 jobId
      3. registerJob(job) → schedule.schedule(task, trigger)
      4. futures.put(job.id(), scheduledFuture)  // 保存引用
  → 返回: "✅ 已创建「早间天气」，每天早上 8:00 推送"
  
  → 用户回复「取消」
  → LLM 调用 schedule_task action=confirm {cancel:true} 或直接走正常 LLM 流程
  → pendingConfirmations.remove(userId)
```

### 5.11 Email Tool 设计

邮件发送不依赖 MCP Server，直接走 Spring Boot 内置的 `JavaMailSender`（`spring-boot-starter-mail`）。

**调用链：**

```
定时调度器 / LLM
    ↓
EmailTool (agent/tool/impl/EmailTool.java)
    ↓
EmailService (service/email/EmailService.java)
    ↓
SmtpEmailService (service/email/impl/SmtpEmailService.java)
    ↓
JavaMailSender (Spring Boot 自动配置)
    ↓
QQ/163 SMTP 服务器 → 收件人邮箱
```

**EmailTool 接口：**

```
name: "email"
description: "发送邮件。使用 SMTP 发送，支持抄送和 HTML。不需先查其他工具，直接调用。"
parameters:
  - to      : 收件人邮箱（必填），如 boss@company.com
  - subject : 邮件主题（必填）
  - body    : 邮件正文（必填），支持纯文本
  - cc      : 抄送地址（可选），多个用逗号分隔
  - html    : 是否 HTML 格式（可选，默认 false）
```

**邮件内容生成策略：**

定时任务触发时，邮件正文有两种来源：

| 来源 | 说明 | 示例 |
|------|------|------|
| 静态内容 | 创建任务时就确定的文字 | 「该交周报了，请于今日 17:00 前提交」 |
| 动态内容 | 执行时调 Tool 获取结果填入 | 先调 weather 取天气 → 作为正文发邮件 |

> 动态内容实现：`tool_input` 中支持占位符 `{tool_output}`，执行时 `ScheduledJobService` 先调实际 Tool 获取结果，替换后作为邮件正文。

**依赖与配置：**

```xml
<!-- pom.xml -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-mail</artifactId>
</dependency>
```

```properties
# application.properties（敏感信息放 application-local.properties）
spring.mail.host=smtp.qq.com
spring.mail.port=587
spring.mail.username=${EMAIL_USERNAME:}
spring.mail.password=${EMAIL_PASSWORD:}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true
```

**常见邮箱 SMTP 配置：**

| 邮箱 | host | port | 授权码获取 |
|------|------|------|-----------|
| QQ邮箱 | smtp.qq.com | 587 | 设置 → 账户 → POP3/SMTP → 生成授权码 |
| 163邮箱 | smtp.163.com | 465 | 设置 → POP3/SMTP/IMAP → 新增授权码 |
| Gmail | smtp.gmail.com | 587 | 账户 → 安全性 → 应用专用密码 |

**发送限制：**

| 限制项 | 值 | 原因 |
|--------|-----|------|
| 单次收件人上限 | 5 个 | 防止滥发 |
| 每用户每日上限 | 20 封 | QQ 邮箱日限额 500，保守预留 |

## 六、与现有系统集成

| 系统 | 集成方式 |
|------|---------|
| `agentTaskScheduler` | 直接注入，RECURRING → `scheduler.schedule(task, new CronTrigger(cronExpr))`，ONCE → `scheduler.schedule(task, Instant.from(fireAt))` |
| `longTermJdbcTemplate` | 复用 PostgreSQL 连接池，不需要新数据源。DDL 在 Store `@PostConstruct` 中执行 |
| `ToolRegistry` | 注入以执行 Tool |
| `IlinkService` | 注入 `IlinkService`，其内部持有全局 `ILinkClient`（Bot 唯一），通过 `ilinkService.getClient().sendText(userId, text)` 推送消息 |
| `LlmClient` | 用于纯文本提醒时生成消息（可选，reminder 也可直接用 description） |
| `JavaMailSender` | Spring Boot 自动配置，`EmailTool` 直接注入发邮件 |

### 6.1 ScheduledFuture 生命周期管理

`ScheduledJobService` 内部维护 `Map<Long, ScheduledFuture<?>>`：

| 操作 | 动作 |
|------|------|
| 创建/恢复任务 | `futures.put(jobId, future)` |
| 删除任务 | `futures.remove(jobId).cancel(false)` |
| 停用任务 | `futures.remove(jobId).cancel(false)`，DB 标记 `enabled=false` |
| 重试/重新启用 | 重新 `schedule()` → `futures.put(jobId, newFuture)` |
| 一次性执行完 | `futures.remove(jobId)`，DB 删除记录 |
| 启动恢复前 | 遍历旧 `futures`，逐个 cancel → 清空 → 从 DB 重新注册 |

### 6.2 One-time task 过期清理

一次性任务 `fire_at` 已过且未在启动时补执行（超过 24h），自动删除不入库。

### 6.3 ILinkClient 保活

`IlinkService` 在 Bot 启动时完成一次扫码登录，内部维护长轮询心跳。定时任务执行时直接复用其 `ILinkClient` 实例。若心跳断开（极少见），`sendText` 抛异常 → 走失败处理流程（失败通知用户）。

## 七、配置项

```properties
# 定时任务
agent.scheduler.jobs.max-per-user=10
agent.scheduler.pool-size=8            # 已有，复用
agent.scheduler.missed-max-age=24h     # 一次性任务过期超过此时间不再补执行

# 邮件发送（敏感信息放 application-local.properties）
spring.mail.host=smtp.qq.com
spring.mail.port=587
spring.mail.username=${EMAIL_USERNAME:}
spring.mail.password=${EMAIL_PASSWORD:}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true

# 邮件限额
agent.email.max-recipients=5           # 单次最多收件人数
agent.email.max-per-day=20             # 每用户每日上限
```

## 八、风险与缓解

| 风险 | 严重度 | 缓解 |
|------|--------|------|
| 服务器宕机期间错过执行 | 🔴 高 | 启动时比较 last_fired_at 与 cron，最多补执行 1 次 |
| Tool API 临时不可用 | 🟡 中 | 下次自动重试；连续 3 次失败才停用 |
| 单次执行抛异常 | 🟢 低 | try-catch 包裹，异常不传播到调度线程 |
| 上次未跑完下次又触发 | 🟡 中 | ConcurrentHashMap 执行锁，防并发 |
| 长时间任务阻塞调度线程 | 🟡 中 | 异步提交到 messageTaskExecutor，立即释放调度线程 |
| 重复任务长期失败无人知 | 🔴 高 | 3 次连续失败自动停用 + 推送告警 |
| 用户大量创建垃圾任务 | 🟢 低 | 10 个上限 + 创建需确认 |
| cron 表达式错误 | 🟢 低 | LLM 生成 + CronExpression.parse() 校验 |
| 时区混乱 | 🟡 中 | 统一 Asia/Shanghai，启动时打印当前时间 |
| 优雅关闭时任务被 kill | 🟡 中 | waitForTasksToCompleteOnShutdown=true，await 60s |
| cron 重复注册（内存泄漏） | 🔴 高 | ScheduledFuture 存入 Map，恢复前先 cancel 旧的 |
| 邮件滥发（垃圾邮件） | 🔴 高 | 每用户每日 20 封上限 + 单次 5 个收件人上限 |
| SMTP 认证失败 | 🟡 中 | 启动时校验 JavaMailSender 连接，配置错误即时发现 |
| 邮件被拦截/进垃圾箱 | 🟢 低 | 使用 QQ/163 官方 SMTP，DKIM/SPF 自带 |

## 九、文件清单

| 文件 | 操作 | 说明 |
|------|------|------|
| **定时任务系统** | | |
| `agent/scheduler/ScheduledJob.java` | 新增 | 实体 record |
| `agent/scheduler/ScheduledJobStore.java` | 新增 | PG CRUD + @PostConstruct DDL |
| `agent/scheduler/ScheduledJobService.java` | 新增 | 核心业务逻辑 |
| `agent/scheduler/ScheduledJobBootstrapper.java` | 新增 | 启动恢复 |
| `agent/tool/impl/ScheduleTaskTool.java` | 新增 | LLM 管理 Tool |
| **邮件发送** | | |
| `service/email/EmailService.java` | 新增 | 邮件发送接口 |
| `service/email/impl/SmtpEmailService.java` | 新增 | Spring Mail 实现 |
| `agent/tool/impl/EmailTool.java` | 新增 | LLM 邮件 Tool |
| **配置** | | |
| `pom.xml` | 修改 | 新增 `spring-boot-starter-mail` |
| `application.properties` | 修改 | 新增 `agent.scheduler.*` + `spring.mail.*` |

