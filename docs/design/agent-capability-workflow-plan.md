# Agent Capability / Workflow Implementation Plan

> **For agentic workers:** Implement task-by-task. Spec: `docs/design/agent-capability-workflow-design.md`  
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Travel 从「固定步骤流水线」改为「Agent 规划 + Capability 调用」；滴滴/麦当劳保留 Workflow，仅加固入口/退出归属。

**Architecture:** 新增 Travel Capability 规划器与执行器，旁路默认 `SkillExecutor` 全套步骤表；`AgentDispatcher` 在 `TRAVEL`/`CONTINUE_TRAVEL` 走新路径（可用开关回退）。交易域继续 LLM-First + 硬格式；补只读不进 Workflow 的单测。

**Tech Stack:** Java 21, Spring Boot, 现有 `LlmClient` / `ToolRegistry` / `AgentMessageRouter`

## Global Constraints

- 遵循 `docs/架构规范.md` 分层：第三方 API 只在 `service/`
- 新增/修改 Java 类与 public 方法必须中文 Javadoc
- 方案 B：Travel 先行；不重写滴滴/麦当劳 FSM 内部
- 不引入多进程 Domain Agent
- 特性开关默认：**新路径开启**（`agent.travel.capability-path=true`），可关回旧 SkillExecutor
- YAGNI：一期不做完整 Domain Pack 插件体系

## File Map

| 文件 | 职责 |
|------|------|
| `agent/skill/travel/TravelCapability.java` | 能力枚举：TICKET/WEATHER/GUIDE/POI/HOTEL/FOOD/ROUTE |
| `agent/skill/travel/TravelTaskContext.java` | 会话级任务上下文（city/days/origin/date/…） |
| `agent/skill/travel/TravelTaskStore.java` | 用户 → TravelTaskContext 存储（可先内存+TTL，对齐其它 Store） |
| `agent/skill/travel/TravelCapabilityPlanner.java` | LLM/规则：本轮要调哪些 capability + 槽位 |
| `agent/skill/travel/TravelCapabilityExecutor.java` | 按清单调 Tool，汇总回复 |
| `agent/AgentDispatcher.java` | TRAVEL 路由接到新执行器 |
| `application.properties` | `agent.travel.capability-path` |
| `TravelSkill` / `SkillExecutor` | 旧路径保留作 fallback；不再作为默认 |
| 测试 | Planner/Executor/Dispatcher 集成级单测 |

---

### Task 1: TravelCapability + TaskContext + Store

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelCapability.java`
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelTaskContext.java`
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelTaskStore.java`
- Test: `src/test/java/com/example/demo/agent/skill/travel/TravelTaskStoreTest.java`

**Interfaces:**
- Produces: `TravelCapability` enum；`TravelTaskContext` record/class（slots + hint）；`TravelTaskStore.get/save/clear(userId)`

- [ ] **Step 1:** 写 `TravelTaskStoreTest`（save → get；TTL/clear）
- [ ] **Step 2:** 实现枚举、Context、Store（中文 Javadoc；Clock 注入）
- [ ] **Step 3:** 跑通单测

---

### Task 2: TravelCapabilityPlanner（规划本轮能力集）

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelCapabilityPlanner.java`
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelPlan.java`（capabilities + slots + askUser 可选）
- Test: `src/test/java/com/example/demo/agent/skill/travel/TravelCapabilityPlannerTest.java`

**Interfaces:**
- Consumes: `LlmClient`；`TravelTaskContext`；用户原文
- Produces: `TravelPlan plan(userId, message, ctx)`  
  - 规则优先：菜单「3」/`ticket` csv → 仅 `TICKET`  
  - 「天气」→ 仅 `WEATHER`  
  - 复杂句 → LLM JSON：`{"capabilities":["ticket","weather"],"origin":"","destination":"","date":"","ask":""}`

- [ ] **Step 1:** 单测：`resolveCapabilities` 风格 — 「3」→ `[TICKET]`；「杭州下雨吗」→ `[WEATHER]`；「全都要」→ 多能力（可 mock LLM）
- [ ] **Step 2:** 实现规则分支 + LLM 兜底解析（失败降级：有 destination 则 GUIDE 三件套 guide/poi/weather）
- [ ] **Step 3:** 缺 `origin` 且需要 TICKET 时 `ask="查车票需要出发地，你从哪出发？"`，不调 Tool

---

### Task 3: TravelCapabilityExecutor（执行 + 汇总）

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/travel/TravelCapabilityExecutor.java`
- Test: `src/test/java/com/example/demo/agent/skill/travel/TravelCapabilityExecutorTest.java`

**Interfaces:**
- Consumes: `ToolRegistry`、`LlmClient`、`TrainStationResolver`/`WeatherCityResolver`（复用 SkillExecutor 内同类逻辑，可抽私有协作或注入现有 bean）
- Produces: `boolean handle(userId, message, ReplySender)` — 更新 TaskStore；追问或执行能力；汇总发送

- [ ] **Step 1:** 单测 mock Tool：仅 TICKET 时只调用 `train_ticket` 一次；失败时回复含错误原文（非「暂未查到」）
- [ ] **Step 2:** 实现各 capability → Tool JSON 映射（对齐现 TravelSkill inputExpr）
- [ ] **Step 3:** 多能力时顺序执行后 LLM 短汇总；单能力可直接回 Tool 文本（车票）或短润色
- [ ] **Step 4:** 与旧 `TravelSkill.summaryPrompt` 对齐「禁止含糊暂未查到」约束

---

### Task 4: Dispatcher 接入 + 特性开关

**Files:**
- Modify: `src/main/resources/application.properties` — `agent.travel.capability-path=true`
- Modify: `src/main/java/com/example/demo/agent/AgentDispatcher.java` — `TRAVEL` / `CONTINUE_TRAVEL` 分支
- Modify: `src/main/java/com/example/demo/agent/routing/contributor/TravelRouteContributor.java` — context 可读 TaskStore 摘要（可选）
- Test: Dispatcher 或集成测（mock Planner/Executor）

**Interfaces:**
- 开关关闭时：保持现有 `SkillExecutor` Travel 路径
- 开关开启时：`CONTINUE_TRAVEL` / `TRAVEL` → `TravelCapabilityExecutor`

- [ ] **Step 1:** 接入开关与分支
- [ ] **Step 2:** 确认路由仍可 `travel` / `continue_travel`（pending 语义：有 TaskContext 或旧 pending 均可 continue）
- [ ] **Step 3:** 清理：新路径下不再依赖「假 pending 步骤表」；若需 continue，以 TaskStore 非空为准（TravelRouteContributor.enrichContext）

**注意：** 旧 `SkillExecutor` Travel pending 与新 TaskStore 并存时，enrichContext 应：`taskStore 有值 || skillExecutor pending` → travelPending=true，避免 continue 丢会话。

---

### Task 5: 旁路旧 Travel 流水线默认行为

**Files:**
- Modify: `TravelSkill.java` — 文档标注 deprecated for default path；保留 fallback
- Modify: `docs/design/travel-skill-v3-modes-design.md` — 状态改为「模式映射到 Planner，不再强制步骤链」
- Modify: `docs/架构规范.md` — Skill 节增加 Capability/Workflow 指针

- [ ] **Step 1:** 更新文档交叉引用
- [ ] **Step 2:** 标记设计文档 `agent-capability-workflow-design.md` 状态为「B1 实施中」

---

### Task 6: 交易域 B2 加固（轻量）

**Files:**
- Test: `McDonaldsRouteContributor` / Router — 「麦当劳有什么优惠」idle → CHAT（已有则补）
- Test: 双 Skill 取消反例保持绿
- Optional: Chat prompt / 只读查询不 `skill_invoke` 进点餐（若仍有后门则堵）

- [ ] **Step 1:** 补/确认只读不进 Workflow 单测
- [ ] **Step 2:** 确认 LLM-First + OTP 硬格式测试仍绿

---

### Task 7: 手工验收清单

- [ ] 开开关重启：`国庆北京5天` → `3` → `杭州` → **仅查票**；国庆未开售时话术含真实原因
- [ ] Travel 后追问 `杭州今天下雨吗` → 只天气，不问人数
- [ ] `帮我叫车` 可进入滴滴；点餐中 `取消` 不进选车型
- [ ] `agent.travel.capability-path=false` 可回退旧路径

---

## Risks

| 风险 | 缓解 |
|------|------|
| 新旧 pending 双轨 | enrichContext 合并；验收 continue |
| Planner LLM 不稳 | 菜单数字/关键词规则优先 |
| 抽 resolver 重复代码 | 优先调用现有 bean，少复制 |

## Out of Scope (this plan)

- 多 Agent 进程  
- 重写 Didi/MCD 状态机  
- Capability 插件热加载  

---

## Execution note

确认本计划后，按 Task 1→7 顺序实现；每 Task 结束跑相关单测。用户未要求时不自动 commit。
