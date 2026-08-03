# 滴滴关闭续聊表 Implementation Plan

> For agentic workers. Design: `docs/design/didi-closed-continue-table-design.md`

**Goal:** `WAITING_LOCATION_CONFIRM` 只用白名单 CONTINUE；未命中让出；明确点餐 SWITCH 挂起滴滴。

**Files:**
- `DidiIntent.java` — `LocationConfirmKind` + `classifyLocationConfirm`；`isActiveFlowReply` 只认白名单
- `DidiSkillExecutor.java` — 按分类推进，禁止默认重解
- `DidiRouteContributor.java` — 他域 SWITCH 快路
- 单测：`DidiIntentTest`、`DidiSkillExecutorTest`、`AgentMessageRouterTest`

## Task 1: Intent 关闭表
## Task 2: Executor
## Task 3: Routing SWITCH
## Task 4: Tests
