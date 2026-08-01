# DidiRideSkill Implementation Plan

> **For agentic workers:** 按 Task 顺序执行；每 Task 完成后跑对应测试。用户明确回复「开始实现」后再动 `src/`。

**Goal:** 用独立 `DidiSkillExecutor` 接管全部滴滴多轮流程，ChatHandler 不再暴露 `didi_ticket`。

**Architecture:** `AgentDispatcher` 优先调用 `DidiSkillExecutor`；状态机 + `DidiRideSession` 管理多轮；底层复用 `DidiTool` / `ContextMemory`；不修改 `SkillExecutor` / `TravelSkill`。

**Tech Stack:** Java 21, Spring Boot, 现有 `DidiApiClient` MCP, JUnit 5, Mockito

**Spec:** [`docs/design/didi-ride-skill-design.md`](didi-ride-skill-design.md)

## Global Constraints

- 不修改 `SkillExecutor.java`、`TravelSkill.java`、`Skill.java`
- 新增/修改 Java 类与方法必须中文 Javadoc（`.cursor/rules/javadoc-standards.mdc`）
- 第三方 MCP 只在 `service/didi/`；编排放在 `agent/skill/didi/`
- 滴滴场景不注入 RAG（沿用 `MemoryService` 现有跳过逻辑）
- 查单串行，间隔 200ms（与 `DidiTool.list_orders` 一致）

---

## File Map

| 文件 | 职责 |
|------|------|
| `agent/skill/didi/DidiRideSession.java` | 状态枚举 + 槽位 + 时间戳 record |
| `agent/skill/didi/DidiRideSessionStore.java` | userId → session，TTL 清理 |
| `agent/skill/didi/DidiIntent.java` | 意图枚举 + 规则匹配 |
| `agent/skill/didi/DidiSkillExecutor.java` | tryHandle、状态机、调 DidiTool |
| `agent/AgentDispatcher.java` | Didi 优先拦截 |
| `agent/tool/impl/DidiTool.java` | supports() → false |
| `agent/llm/PromptBuilder.java` | 移除 Chat 侧滴滴规则 |
| `agent/handler/impl/MemoryClearHandler.java` | 清除 DidiRideSession |
| `docs/ARCHITECTURE.md` | 补充 DidiSkill 链路 |

---

### Task 1: Session 与意图模型

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/didi/DidiRideSession.java`
- Create: `src/main/java/com/example/demo/agent/skill/didi/DidiRideSessionStore.java`
- Create: `src/main/java/com/example/demo/agent/skill/didi/DidiIntent.java`
- Test: `src/test/java/com/example/demo/agent/skill/didi/DidiIntentTest.java`

**Interfaces:**
- Produces: `DidiRideSession.State` enum: `IDLE`, `WAITING_CAR_TYPE`, `WAITING_CANCEL_CONFIRM`, `DONE`
- Produces: `DidiRideSessionStore.save/get/clear/removeExpired`
- Produces: `DidiIntent.detect(message, sessionState)` → `Optional<DidiIntent>`

- [ ] **Step 1: 写 DidiIntentTest**

```java
@Test
void detect_estimate_fromDidiKeyword() {
    assertEquals(DidiIntent.ESTIMATE,
            DidiIntent.detect("滴滴从南京南到中山陵多少钱", null).orElseThrow());
}

@Test
void detect_selectCar_onlyWhenWaiting() {
    assertTrue(DidiIntent.detect("快车", DidiRideSession.State.WAITING_CAR_TYPE).isPresent());
    assertTrue(DidiIntent.detect("快车", null).isEmpty());
}
```

- [ ] **Step 2: 运行测试，确认 FAIL**

Run: `mvn test -Dtest=DidiIntentTest`

- [ ] **Step 3: 实现 DidiRideSession、Store、DidiIntent**

- [ ] **Step 4: 运行测试 PASS**

- [ ] **Step 5: 更新 design doc 状态为「Task 1 完成」**（可选注释）

---

### Task 2: DidiSkillExecutor 核心（estimate → 选车型）

**Files:**
- Create: `src/main/java/com/example/demo/agent/skill/didi/DidiSkillExecutor.java`
- Test: `src/test/java/com/example/demo/agent/skill/didi/DidiSkillExecutorTest.java`

**Interfaces:**
- Consumes: `DidiRideSessionStore`, `ToolRegistry`, `LlmClient`（槽位提取）, `ContextMemory`
- Produces: `boolean tryHandle(String userId, String message, ILinkClient client)`

- [ ] **Step 1: 写 DidiSkillExecutorTest（Mock ToolRegistry）**

```java
@Test
void estimate_thenWaitingCarType() throws Exception {
    when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("estimate")))
            .thenReturn("【滴滴打车估价】\n快车 ¥15");
    assertTrue(executor.tryHandle("u1", "滴滴从南京南到中山陵多少钱", client));
    verify(client).sendText(eq("u1"), contains("快车")); // 展示估价
    DidiRideSession s = store.get("u1").orElseThrow();
    assertEquals(DidiRideSession.State.WAITING_CAR_TYPE, s.state());
}

@Test
void selectCar_createsOrder() throws Exception {
    store.save("u1", sessionWaitingCarType());
    when(toolRegistry.execute(eq("didi_ticket"), eq("u1"), contains("create")))
            .thenReturn("【滴滴打车下单】\n订单号：O1");
    assertTrue(executor.tryHandle("u1", "快车", client));
    verify(toolRegistry).execute(eq("didi_ticket"), eq("u1"), contains("\"car_type\":\"快车\""));
}
```

- [ ] **Step 2: FAIL → 实现 estimate/create 分支 + LLM 槽位提取（origin/destination/city）**

- [ ] **Step 3: PASS**

- [ ] **Step 4: 缺起终点时反问，不进入 estimate**

---

### Task 3: AgentDispatcher 接入

**Files:**
- Modify: `src/main/java/com/example/demo/agent/AgentDispatcher.java`
- Test: 在 `DidiSkillExecutorTest` 或轻量集成测试验证 dispatch 顺序

**Interfaces:**
- Consumes: `DidiSkillExecutor.tryHandle`
- 插入位置：`SkillExecutor.tryHandle` **之前**

- [ ] **Step 1: 注入 DidiSkillExecutor**

- [ ] **Step 2: dispatch 中文字消息先调 didi，true 则 return**

- [ ] **Step 3: 编译 `mvn compile`**

---

### Task 4: ChatHandler 隔离

**Files:**
- Modify: `src/main/java/com/example/demo/agent/tool/impl/DidiTool.java`
- Modify: `src/main/java/com/example/demo/agent/llm/PromptBuilder.java`
- Test: `DidiToolTest.supports_returnsFalse`

- [ ] **Step 1: DidiTool.supports() 恒 false**

- [ ] **Step 2: PromptBuilder 删除 didi_ticket 相关规则行**

- [ ] **Step 3: 测试 PASS + AmapToolTest 仍 PASS**

---

### Task 5: list_orders / query / cancel

**Files:**
- Modify: `src/main/java/com/example/demo/agent/skill/didi/DidiSkillExecutor.java`
- Test: 扩展 `DidiSkillExecutorTest`

- [ ] **Step 1: list_orders 意图 → 单次调 didi_ticket list_orders**

- [ ] **Step 2: query(order_id) 意图**

- [ ] **Step 3: cancel 二次确认（WAITING_CANCEL_CONFIRM + 确认词）**

- [ ] **Step 4: MemoryClearHandler 清除 session store**

---

### Task 6: 文档与回归

**Files:**
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/design/didi-ride-skill-design.md`（状态 → 已实现）

- [ ] **Step 1: 跑 `mvn test` 全量或至少 skill + didi + handler 相关**

- [ ] **Step 2: 更新 ARCHITECTURE 消息流图（Didi 分支）**

- [ ] **Step 3: 手工清单**

  - 清空记忆 → 滴滴估价 → 快车 → list_orders
  - 非滴滴消息仍走 ChatHandler
  - TravelSkill 仍正常匹配

---

## Spec Coverage Check

| Spec 章节 | Task |
|-----------|------|
| 全部滴滴走 Skill | Task 3, 4 |
| 官方 workflow | Task 2 |
| 独立 Executor | Task 2, 3 |
| 状态机 | Task 1, 2 |
| list/query/cancel | Task 5 |
| Chat 隔离 | Task 4 |
| MemoryClear | Task 5 |
| 不改 SkillExecutor | Global Constraints |

## Execution Options

**Phase 1（v1）**：已完成。

**Phase 2（上下车点确认）**：已实现 — 见 [`didi-ride-skill-v2-location-confirm-plan.md`](didi-ride-skill-v2-location-confirm-plan.md)。

实现 v2 时：

1. **本会话逐步执行** — 每 Task 完成后汇报  
2. **你回复「开始实现」** — 从 Task 7 按序写代码  

**请确认 plan 后回复「开始实现」，我再动 `src/`。**
