# DidiRideSkill v2：上下车点确认 — 实现计划

> **前置**：v1 已实现；设计见 [`didi-ride-skill-design.md`](didi-ride-skill-design.md) §5、§4。  
> **触发**：用户确认采用「解析 POI → 展示 → 用户确认 → 估价」流程（2026-07-30）。  
> **约束**：用户回复「开始实现」后再修改 `src/`。

---

## Goal

在 `taxi_estimate` 之前增加 **`WAITING_LOCATION_CONFIRM`** 步骤：MCP `maps_textsearch` 解析上下车点，展示给用户确认，确认后再估价/下单。

## Architecture

```
estimate 意图 + 槽位齐全
  → DidiApiClient.searchPoi(origin) + searchPoi(destination)
  → 展示 POI 名称/地址
  → WAITING_LOCATION_CONFIRM
  → 用户「确认」
  → DidiTool estimate（带已确认 lng/lat，跳过 geocode）
  → WAITING_CAR_TYPE → create
```

## Global Constraints

- 不修改 `SkillExecutor.java`、`TravelSkill.java`、`Skill.java`
- 中文 Javadoc
- MCP 调用只在 `service/didi/`
- `AgentMessageRouter` 快路增加 `WAITING_LOCATION_CONFIRM` → `continue_didi`

---

## Phase 2 Tasks

### Task 7: POI 候选模型与 searchPoi

**Files:**
- Create: `src/main/java/com/example/demo/service/didi/DidiPoiCandidate.java`
- Modify: `src/main/java/com/example/demo/service/didi/impl/DidiApiClient.java`
- Test: `src/test/java/com/example/demo/service/didi/impl/DidiApiClientGeocodeTest.java`

**Interfaces:**
- `DidiPoiCandidate` record: `displayName`, `address`, `lng`, `lat`, `score`
- `DidiApiClient.searchPoi(String keyword, String city)` → `List<DidiPoiCandidate>`（Top 3，已打分排序）
- 复用 `collectPoiCandidates` + `scorePoi`；`pinnedCoordinates` 命中时返回单条

- [ ] 实现 `searchPoi` 与单元测试（mock `callTool` 或反射测解析）
- [ ] 单测：西湖候选中风景名胜排在龙井前

---

### Task 8: DidiTool resolve_poi

**Files:**
- Modify: `src/main/java/com/example/demo/agent/tool/impl/DidiTool.java`
- Modify: `src/main/java/com/example/demo/service/didi/DidiRideService.java` + `DidiMockService.java`
- Test: `src/test/java/com/example/demo/agent/tool/impl/DidiToolTest.java`

**Interfaces:**
- `action=resolve_poi`：`origin`, `destination`, `city`（可选）
- 返回格式化文本 + 结构化字段供 Executor 解析（或 service 返回 `DidiResolveOutcome`）

- [ ] `resolve_poi` 调两次 searchPoi，合并展示文案
- [ ] estimate 在有 `origin_lat/lng` + `dest_lat/lng` 时跳过 geocode（已有，确认沿用）

---

### Task 9: 状态机 WAITING_LOCATION_CONFIRM

**Files:**
- Modify: `DidiRideSession.java` — 新状态 + `resolvedOrigin/Destination` + 坐标 + 可选候选 JSON
- Modify: `DidiSkillExecutor.java`
- Modify: `DidiIntent.java` — `confirm_location`、纠错关键词
- Modify: `AgentMessageRouter.java` — 快路 `WAITING_LOCATION_CONFIRM`
- Test: `DidiSkillExecutorTest.java`, `AgentMessageRouterTest.java`

**行为:**
- `handleEstimate`：槽位齐全 → 调 `resolve_poi` → 存 session → `WAITING_LOCATION_CONFIRM` → 发确认话术
- `handleLocationConfirm`：
  - 「确认/对/好的」→ estimate（传坐标）→ `WAITING_CAR_TYPE`
  - 「取消叫车」→ 清 session → DONE
  - 「不对/改成…」→ 规则提取新词重 resolve（v2.0 可先支持整句重说 destination）
  - 「选 2」→ 从候选列表切换（若 Task 7 存了 candidates）

- [ ] 单测：resolve → 确认 → estimate 状态链
- [ ] 单测：WAITING_LOCATION_CONFIRM 时「确认」不触发 cancel 流程

---

### Task 10: 文档与回归

**Files:**
- Modify: `docs/ARCHITECTURE.md` — 消息流增加 POI 确认
- Modify: `docs/design/didi-ride-skill-design.md` — 状态改为 v2 已实现

**手工清单:**
- [ ] 高桥云港 → 西湖：展示 POI → 确认 → 估价 → App 目的地正确
- [ ] 说「不对，下车改断桥」→ 重新解析
- [ ] 选车型 / 取消订单 / 规则快路仍正常

---

## Spec Coverage

| 设计 § | Task |
|--------|------|
| §5.1 流程 | 7, 8, 9 |
| §5.3 不必 LLM | 7, 8 |
| §5.4 会话字段 | 9 |
| §4 状态机 | 9, 10 |

---

## Execution

回复 **「开始实现」** 后从 Task 7 按序执行。
