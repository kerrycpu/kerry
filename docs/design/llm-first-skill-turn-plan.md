# LLM-First Skill Turn Implementation Plan

> **For agentic workers:** Implement task-by-task. Spec: `docs/design/llm-first-skill-turn-design.md`

**Goal:** Active Skill 轮次改为 LLM-first 裁决；仅 OTP/手机号/Token 硬格式走规则；消灭「取消→选车型」规则抢跑。

**Architecture:** `AgentMessageRouter` 在有 active session 时只允许 hard-format continue；否则带 Step Cards 调 LLM。`tryContinueFastRoute` 语义路径掏空。

**Tech Stack:** Java 21, Spring, existing `LlmClient` / `RouteDecision`

## Global Constraints

- 方案 B：硬格式白名单仅 BIND_PHONE / BIND_OTP / BIND_TOKEN
- 一期不重写各 Executor 内部全部关键词
- 中文 Javadoc

---

### Task 1: SkillStepCard + HardFormat

**Files:**
- Create: `src/main/java/com/example/demo/agent/routing/SkillStepCard.java`
- Create: `src/main/java/com/example/demo/agent/routing/HardFormatContinue.java`
- Modify: `SkillRouteContributor.java` — `stepCards(ctx)`；`tryContinueFastRoute` 文档改为仅硬格式

### Task 2: Router LLM-first

**Files:**
- Modify: `AgentMessageRouter.java` — active 时 hard-format → else LLM；prompt 拼 Step Cards；强化反例

### Task 3: Contributors Step Cards + 掏空语义 continue

**Files:**
- Modify: `DidiRouteContributor` / `McDonaldsRouteContributor` / `TravelRouteContributor`

### Task 4: Tests

**Files:**
- Modify/Create: `AgentMessageRouterTest` / `DualSkillContinueTest` / `HardFormatContinueTest`

**验收:**
- 双 Skill +「取消」→ 不 CONTINUE_DIDI（mock LLM → chat/clear_mcd 或 continue_mcd）
- OTP → 不调 LLM
