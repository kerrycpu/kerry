# Culture Domain（非遗）Implementation Plan

> **For agentic workers:** Implement task-by-task. Spec: `docs/design/culture-agent-design.md`  
> Steps use checkbox (`- [ ]`) syntax for tracking.  
> **未获用户明确「开始实现」前，不要改业务代码。**

**Goal:** 新增与 Travel 同级的 Culture Capability 域：文本讲解 + 图片识别讲解；Master 可路由 `culture` / `continue_culture`。

**Architecture:** 镜像 Travel Capability：`CultureCapabilityPlanner` 规划本轮能力，`CultureCapabilityExecutor` 执行 LOOKUP/IDENTIFY/EXPLAIN；种子目录 + `web_search` 降级；视觉复用 `ImageFlowService`。特性开关 `agent.culture.capability-path`（默认 true）。

**Tech Stack:** Java 21, Spring Boot, 现有 `LlmClient` / `ToolRegistry` / `AgentMessageRouter` / `ImageFlowService` / `ReplyService`

## Global Constraints

- 遵循 `docs/架构规范.md`：第三方 API 只在 `service/`；Handler/Contributor 薄适配
- 新增/修改 Java 类与 public 方法必须中文 Javadoc
- Skill ≠ 固定流程：禁止 `SkillExecutor` 步骤表实现 Culture
- 一期不做兴趣推荐、不做 Travel↔Culture 协作、不上独立进程
- RAG 总开关可关：必须有种子或搜索降级
- YAGNI：一期可不加 `CultureLookupTool`（Executor 直调 `HeritageCatalogService`）；Tool 可放 Task 5 可选
- 提交仅在用户要求时进行

## File Map

| 文件 | 职责 |
|------|------|
| `agent/skill/culture/CultureCapability.java` | EXPLAIN / IDENTIFY / LOOKUP |
| `agent/skill/culture/HeritageEntry.java` | 结构化非遗条目 |
| `agent/skill/culture/CultureTaskContext.java` | topic / visualDesc / pendingAsk |
| `agent/skill/culture/CultureTaskStore.java` | 按 userId 存取上下文 |
| `agent/skill/culture/CulturePlan.java` | 本轮规划 |
| `agent/skill/culture/CultureCapabilityPlanner.java` | 规则 + LLM 兜底 |
| `agent/skill/culture/CultureCapabilityExecutor.java` | 执行 + 回复 |
| `service/culture/HeritageCatalogService.java` | 加载种子 JSON、按名/别名查找 |
| `resources/culture/heritage-seed.json` | 少量种子（苏绣、京剧脸谱、剪纸等） |
| `agent/routing/contributor/CultureRouteContributor.java` | 路由 + dispatch |
| `AgentRoute` / `RouteDecision` / `RouteContext` / `AgentMessageRouter` | 扩展 culture 枚举与提示 |
| `AgentDispatcher` / `MemoryClearHandler` | 注册 contributor、清空 TaskStore |
| `application.properties` | `agent.culture.capability-path=true` |
| 测试 | Planner / Store / Catalog / Executor / 路由相关 |

---

### Task 1: 模型 + TaskStore + 种子目录

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/culture/CultureCapability.java`
- Create: `src/main/java/com/example/demo/agent/skill/culture/HeritageEntry.java`
- Create: `src/main/java/com/example/demo/agent/skill/culture/CultureTaskContext.java`
- Create: `src/main/java/com/example/demo/agent/skill/culture/CultureTaskStore.java`
- Create: `src/main/java/com/example/demo/service/culture/HeritageCatalogService.java`
- Create: `src/main/resources/culture/heritage-seed.json`（≥3 条：苏绣、京剧脸谱、剪纸）
- Test: `src/test/java/com/example/demo/agent/skill/culture/CultureTaskStoreTest.java`
- Test: `src/test/java/com/example/demo/service/culture/HeritageCatalogServiceTest.java`

**Interfaces:**
- Produces: `CultureTaskStore.get/save/clear(userId)`；`HeritageCatalogService.findByNameOrAlias(String) → Optional<HeritageEntry>`

- [ ] **Step 1:** 写 Store / Catalog 失败单测（save-get-clear；苏绣命中；未知名 empty）
- [ ] **Step 2:** 实现枚举、Entry、Context、Store（Clock+TTL，对齐 TravelTaskStore）
- [ ] **Step 3:** 实现 Catalog：启动加载 seed JSON；名称与 aliases 忽略大小写/空白
- [ ] **Step 4:** 跑通单测

---

### Task 2: CultureCapabilityPlanner

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/culture/CulturePlan.java`
- Create: `src/main/java/com/example/demo/agent/skill/culture/CultureCapabilityPlanner.java`
- Test: `src/test/java/com/example/demo/agent/skill/culture/CultureCapabilityPlannerTest.java`

**Interfaces:**
- Consumes: `LlmClient`（可 mock）；`CultureTaskContext`；用户原文；可选 visualDesc
- Produces: `CulturePlan plan(String message, String visualDesc, CultureTaskContext ctx)`

**规则优先（单测锁死）：**
- 含「介绍/讲解/什么是/讲讲」+ 可抽主题 → `[LOOKUP, EXPLAIN]`，填 topic
- 有 visualDesc 或「这是什么/识别」+ 图语境 → `[IDENTIFY, EXPLAIN]`
- 主题不明且无图 → `askUser=请告诉我你想了解的非遗或传统文化主题`
- 合并追加消息用最后一段（可复用 Travel 的 `[用户追加]` 思路）

- [ ] **Step 1:** 单测上述规则（mock LLM 不调用）
- [ ] **Step 2:** 实现规则分支；复杂句 LLM JSON 兜底  
  `{"capabilities":["lookup","explain"],"topic":"","ask":""}`
- [ ] **Step 3:** 跑通单测

---

### Task 3: CultureCapabilityExecutor（文本讲解）

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/culture/CultureCapabilityExecutor.java`
- Test: `src/test/java/com/example/demo/agent/skill/culture/CultureCapabilityExecutorTest.java`
- Modify: `src/main/resources/application.properties`（加 `agent.culture.capability-path=true`）

**Interfaces:**
- Consumes: Planner、Catalog、`ToolRegistry`（web_search）、`LlmClient`、`ReplyService`、`CultureTaskStore`
- Produces: `void handle(userId, text, visualDesc, ReplySender)`（或与 Travel 对齐的签名）

**执行顺序：**
1. plan；若 `askUser` 非空 → 只回复追问，写 pendingAsk，return  
2. LOOKUP → 条目上下文  
3. 无条目 → `web_search`（query=`{topic} 非物质文化遗产`）  
4. EXPLAIN → LLM 按设计文档结构润色（名称/门类/地域/历史/特点/意义）  
5. 更新 TaskContext.topic；`ReplyService` 出口  

- [ ] **Step 1:** 单测：苏绣 → 回复含「苏绣」与门类/技艺类关键词；Catalog mock/真种子
- [ ] **Step 2:** 实现 Executor（Javadoc；失败友好话术）
- [ ] **Step 3:** 跑通单测

---

### Task 4: 路由接入 Master

**Files:**
- Modify: `src/main/java/com/example/demo/agent/routing/AgentRoute.java`
- Modify: `src/main/java/com/example/demo/agent/routing/RouteDecision.java`
- Modify: `src/main/java/com/example/demo/agent/routing/RouteContext.java`（及构建处）
- Modify: `src/main/java/com/example/demo/agent/routing/AgentMessageRouter.java`（prompt 枚举 + parse）
- Create: `src/main/java/com/example/demo/agent/routing/contributor/CultureRouteContributor.java`
- Modify: `src/main/java/com/example/demo/agent/AgentDispatcher.java`（若需显式列表则注册；Spring 注入 List 则自动）
- Modify: `src/main/java/com/example/demo/agent/handler/impl/MemoryClearHandler.java`（clear CultureTaskStore）
- Modify: `src/main/java/com/example/demo/agent/skill/SkillInvokeService.java`（若有 pending 检查则纳入）
- Test: 扩展 `AgentMessageRouterTest` 或新增 `CultureRouteContributorTest`

**Interfaces:**
- Produces: `AgentRoute.CULTURE` / `CONTINUE_CULTURE`；`RouteDecision.culture()` / `continueCulture()`
- `CultureRouteContributor.dispatch` → Executor（受 `agent.culture.capability-path` 控制）

**路由提示要点：**
- 非遗/传统文化/戏曲/手工艺/文物讲解 → culture  
- 纯行程/车票/天气 → travel  
- 打车/点餐 → didi/mcd  
- continue_culture：仅回答 Culture 追问或紧随识图讲解的短追问  

- [ ] **Step 1:** 单测 parse / factory；开关 false 时不进 Executor（或回 Chat）
- [ ] **Step 2:** 实现 Contributor + Router 扩展 + clear 挂钩
- [ ] **Step 3:** 跑相关单测

---

### Task 5: IDENTIFY（图片）+ 端到端验收用例

**Files:**
- Modify: `CultureCapabilityExecutor` / `Planner`（消费 visualDesc）
- Modify: 接入层择一（设计偏好 A）：  
  - 在 `CultureRouteContributor` / Dispatcher 路径读取 `ContextMemory` pending 图描述或当前消息图；**或**  
  - `ChatHandler`/`DesktopChatService` 在已有 visualDesc 且意图属文化时走 culture（避免二次视觉）
- Test: `CultureCapabilityExecutorTest` 增加「visualDesc=京剧脸谱…」→ 讲解含脸谱/忠勇等要点（可用 stub LLM）

**Interfaces:**
- IDENTIFY：LLM 从 visualDesc 抽 `{topic, category, confidenceNote}`，写入 ctx  
- 再 LOOKUP + EXPLAIN  

- [ ] **Step 1:** 单测带 visualDesc 的 plan/execute（不强制真实图片文件）
- [ ] **Step 2:** 接线：文化意图 + 已有描述不再重复 analyze（文档 A）
- [ ] **Step 3:** 手工验收清单（设计 §12）勾选；更新 `culture-agent-design.md` 状态为「实现中/已落地」

---

### Task 6: 文档交叉引用（随实现收尾）

**Files:**
- Modify: `docs/design/culture-agent-design.md`（状态）
- Modify: `docs/架构规范.md`（Culture Domain 一句 + 指向设计文档）
- Optional: `docs/ARCHITECTURE.md` Tool/路由表补 culture

- [ ] **Step 1:** 实现完成后改状态与规范交叉引用
- [ ] **Step 2:**（仅当用户要求）提交：`feat(culture): 非遗 Capability 域讲解与识图`

---

## Spec Coverage Check

| 设计要求 | 任务 |
|----------|------|
| Capability 非流水线 | Task 2–3 |
| 文本讲解 + 结构 | Task 3 |
| 图片识别讲解 | Task 5 |
| 种子 / RAG 可关降级 | Task 1 + 3 |
| 路由 culture / continue | Task 4 |
| 换话题到打车 | Task 4 提示 + 既有 LLM-First |
| 不做推荐/跨域协作 | 全局约束 |
| 特性开关 | Task 3–4 |

---

## 执行方式

用户确认本计划后，再按 Task 1→5 顺序实现；每 Task 结束跑对应单测。默认不自动 commit。
