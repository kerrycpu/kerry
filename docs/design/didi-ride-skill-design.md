# DidiRideSkill 设计

> **状态**：v2 上下车点确认已实现（2026-07-30）  
> **实现计划**：[`didi-ride-skill-implementation-plan.md`](didi-ride-skill-implementation-plan.md)  
> **关联**：滴滴官方 [didi-ride-skill](https://github.com/didi/didi-ride-skill)、本项目 MCP 层（`DidiApiClient` / `DidiTool`）

---

## 1. 背景与目标

### 问题

当前滴滴走 `ChatHandler` → LLM 自由 Function Calling，导致：

- 重复 estimate / create
- 从 RAG / 对话历史猜测旧订单号
- 并行 query 触发 MCP 限流
- 短句「快车/专车」与多轮上下文衔接不稳定

**v1 上线后新问题**：`maps_textsearch` 在 Skill 内**静默**取首条 POI，「西湖」可能被解析到龙井村等子 POI，用户无法纠正。

### 目标

- **全部滴滴意图**走独立编排，不再经 ChatHandler
- 对齐滴滴官方 workflow：**解析上下车点 → 用户确认 → 估价 → 选车型 → 下单**
- **不修改**通用 `SkillExecutor` / `TravelSkill`（零回归风险）
- 底层继续复用现有 MCP 适配（`DidiTool` → `DidiApiClient`）

### 非目标

- 替换或重写 MCP 客户端
- 预约叫车 cron（官方 Skill 的 OpenClaw cron 能力）
- 地址别名文件 `PREFERENCE.md`（可后续迭代）

---

## 2. 已确认决策

| 项 | v1 | v2（已确认 2026-07-30） |
|----|-----|------------------------|
| 路由 | 统一 `AgentMessageRouter` + `DidiSkillExecutor` | 不变 |
| 交互节奏 | 估价 → 选车型 → create | **解析 POI → 用户确认 → 估价 → 选车型 → create** |
| POI 解析 | estimate 内静默 geocode | **独立 resolve 步骤，展示给用户确认** |
| LLM 角色 | 路由槽位提取 | POI 搜索走 MCP；纠错/歧义可用轻量 LLM（可选） |
| 实现方式 | 独立 `DidiSkillExecutor` | 扩展状态机，不改 `SkillExecutor` |
| 底层 | `DidiTool` + `ContextMemory` | 新增 `resolve_poi`（或 service 方法） |

---

## 3. 架构

```
用户消息
    │
    ▼
AgentDispatcher.dispatch()
    │
    ├─► AgentMessageRouter.route()        ← 统一 LLM + 规则快路
    │
    ├─► DidiSkillExecutor.handleRouted / handleActiveSession
    │       ├─ resolve POI（maps_textsearch）
    │       ├─ 用户确认上下车点
    │       ├─ estimate → create
    │       └─ DidiTool → DidiApiClient (MCP)
    │
    ├─► SkillExecutor（Travel 等，不改动）
    │
    └─► Handler 责任链 (ChatHandler)
            └─ didi_ticket 不对 LLM 暴露
```

### 分层职责

| 层 | 职责 |
|----|------|
| `DidiSkillExecutor` | 意图识别、状态机、多轮编排、**POI 确认话术** |
| `DidiTool` | MCP 薄适配（**resolve_poi** / estimate / create / query / cancel / list_orders） |
| `DidiApiClient` | JSON-RPC；`maps_textsearch` 返回**多条候选** + 择优/固定坐标 |
| `ContextMemory` | **确认后**写入 PendingDidiRide（含坐标）；traceId 仍在 estimate 后写入 |

---

## 4. 状态机

独立会话对象 `DidiRideSession`（**不**复用 Travel 的 `SkillContext`）。

| 状态 | 含义 | 典型触发 |
|------|------|----------|
| `IDLE` | 无进行中会话 | 默认 |
| **`WAITING_LOCATION_CONFIRM`** | **已解析 POI，等待用户确认上下车点** | resolve 成功后 |
| `WAITING_CAR_TYPE` | 估价完成，等待选车型 | estimate 成功后 |
| `WAITING_ORDER_CONFIRM` | 已选车型，等待确认后下单 | 用户选定车型后 |
| `WAITING_CANCEL_CONFIRM` | 待用户确认取消 | 用户说取消某单 |
| `DONE` | 本轮结束 | create/cancel/list 完成后 |

存储：`DidiRideSessionStore`，TTL 与 `agent.memory.ttl` 一致。

### 状态转移（v2）

```
IDLE
  → [意图=估价 & 槽位齐全] → resolve_poi → WAITING_LOCATION_CONFIRM
  → [意图=list_orders] → list_orders → DONE
  → [意图=query & 有 order_id] → query → DONE

WAITING_LOCATION_CONFIRM
  → [用户: 确认/对/好的] → estimate（用已确认坐标）→ WAITING_CAR_TYPE
  → [用户: 不对/改成…/选 2] → 重新 resolve 或换候选 → WAITING_LOCATION_CONFIRM
  → [用户: 取消叫车] → 清除暂存 → DONE

WAITING_CAR_TYPE
  → [用户: 快车/专车/…] → WAITING_ORDER_CONFIRM（展示确认卡片，不下单）

WAITING_ORDER_CONFIRM
  → [用户: 确认] → create → DONE
  → [用户: 车型名] → 更新车型，再展示确认卡片
  → [用户: 换车型/重选] → WAITING_CAR_TYPE
  → [用户: 取消叫车] → 清除暂存 → DONE

IDLE / DONE
  → [意图=cancel] → WAITING_CANCEL_CONFIRM
WAITING_CANCEL_CONFIRM
  → [用户: 确认] → cancel → DONE
  → [用户: 取消] → DONE
```

短句「快车」「专车」：在 `WAITING_CAR_TYPE` 进入确认；在 `WAITING_ORDER_CONFIRM` 更换车型。  
「确认」在 `WAITING_LOCATION_CONFIRM` 表示确认上下车点；在 `WAITING_ORDER_CONFIRM` 表示确认下单；在 `WAITING_CANCEL_CONFIRM` 表示确认取消（上下文由状态区分）。  
详见 [`didi-order-confirm-design.md`](didi-order-confirm-design.md)。

---

## 5. 上下车点确认（v2 核心）

### 5.1 流程

1. 用户口述出发地、目的地（如「高桥云港到西湖」）。
2. 路由/槽位提取得到 `origin`、`destination`、`city`。
3. `DidiLandmarks.enrichAddress` 补全口语 → 搜索关键词。
4. 对起、终点各调 **`maps_textsearch`**（MCP），取 **Top 1** 作为默认展示（内部仍保留 Top 3 供「选 2」）。
5. **向用户展示**（示例）：

   ```
   为您解析到以下上下车点：

   📍 上车：阿里巴巴高桥云港园区
      地址：杭州市余杭区…
   📍 下车：杭州西湖风景名胜区
      地址：杭州市西湖区…

   请确认是否正确。
   · 回复「确认」开始估价
   · 不对请直接说，如「下车改成断桥」或「选 2」
   · 回复「取消叫车」放弃本次
   ```

6. 用户确认后，将**已确认**的名称 + lng/lat 写入 `DidiRideSession` 与后续 `PendingDidiRide`。
7. 调用 `taxi_estimate`（传入已确认坐标，**不再静默 geocode**）。
8. 展示车型价格 → 选车型 → create。

### 5.2 与滴滴 MCP 约束对齐

| MCP 要求 | v2 满足方式 |
|----------|-------------|
| 坐标来自 `maps_textsearch` | resolve 步骤显式调用 |
| 多结果需确认 | 展示默认项 + 支持换候选/口述纠正 |
| 下单前用户明确确认 | 先确认地点，再估价，再选车型 |

### 5.3 POI 解析不必依赖 LLM

| 步骤 | 实现 |
|------|------|
| 口语 → 搜索词 | `DidiLandmarks` + 路由槽位 |
| 调 MCP | `DidiApiClient.searchPoi(keyword, city)` |
| 多条择优 | 现有 `scorePoi` + `pinnedCoordinates` |
| 用户纠错 | 规则重搜；复杂歧义可选 `LlmClient` 提取新关键词 |

### 5.4 会话字段扩展

`DidiRideSession` 增加（或与现有 origin/destination 区分）：

| 字段 | 说明 |
|------|------|
| `resolvedOrigin` / `resolvedDestination` | MCP 返回的 POI 显示名 |
| `originLat/Lng`, `destLat/Lng` | **用户确认后**的坐标 |
| `originCandidates` / `destCandidates` | 可选，JSON 或序列化 Top3 供「选 2」 |

`PendingDidiRide` 仅在 **estimate 成功前** 写入已确认坐标；traceId 仍在 estimate 后写入（与 v1 一致）。

---

## 6. 意图与槽位

### 槽位

| 键 | 说明 | 必填 |
|----|------|:--:|
| `origin` | 用户口述出发地 | 估价链 ✓ |
| `destination` | 用户口述目的地 | 估价链 ✓ |
| `city` | 城市（可选） | |
| `car_type` | 车型 | 下单 ✓ |
| `order_id` | 订单号 | query/cancel ✓ |

### 意图

| 意图 | 说明 |
|------|------|
| `estimate` | 进入 resolve → 确认 → estimate 链 |
| `confirm_location` | 仅 `WAITING_LOCATION_CONFIRM`；用户确认 POI |
| `select_car` | 仅 `WAITING_CAR_TYPE` |
| `list_orders` / `query` / `cancel` | 与 v1 相同 |

---

## 7. ChatHandler 隔离

（与 v1 相同：`DidiTool.supports()=false`，Prompt 无 didi 规则，`MemoryClearHandler` 清 session。）

---

## 8. 文件清单（v2 增量）

| 路径 | 动作 |
|------|------|
| `agent/skill/didi/DidiRideSession.java` | 增加 `WAITING_LOCATION_CONFIRM` + 已确认坐标字段 |
| `agent/skill/didi/DidiSkillExecutor.java` | `handleResolvePoi` / `handleLocationConfirm` |
| `agent/skill/didi/DidiIntent.java` | 确认词、纠错模式 |
| `agent/routing/AgentMessageRouter.java` | 快路：`WAITING_LOCATION_CONFIRM` → `continue_didi` |
| `agent/tool/impl/DidiTool.java` | 可选 `action=resolve_poi` |
| `service/didi/DidiPoiCandidate.java` | 候选 POI record |
| `service/didi/impl/DidiApiClient.java` | `searchPoi` 返回候选列表（复用 collectPoiCandidates） |
| `docs/design/didi-ride-skill-design.md` | 本文档 |
| `docs/design/didi-ride-skill-implementation-plan.md` | Phase 2 任务 |

**仍不修改**：`SkillExecutor.java`、`TravelSkill.java`、`Skill.java`

---

## 9. 测试策略

| 测试 | 内容 |
|------|------|
| `DidiSkillExecutorTest` | resolve → 确认 → estimate → 选车型 |
| `DidiApiClientGeocodeTest` | 多 POI 择优、龙井 vs 风景名胜 |
| `AgentMessageRouterTest` | `WAITING_LOCATION_CONFIRM` 走 continue_didi |
| 手工 | 「高桥云港→西湖」→ 展示 POI → 确认 → 估价 → App 目的地一致 |

---

## 10. 风险与缓解

| 风险 | 缓解 |
|------|------|
| 多一轮交互变慢 | 规则快路、文案简洁；仅 estimate 前多一步 |
| 确认/取消词冲突 | 状态机区分 `WAITING_LOCATION_CONFIRM` vs `WAITING_CANCEL_CONFIRM` |
| 用户说「不对」难解析 | 先规则重搜；必要时 LLM 提取新 destination |
| 龙井类 POI 错误 | 确认屏展示全名 + 地址；用户可见可改 |

---

## 11. v1 实现记录（归档）

v1 状态：`IDLE → estimate → WAITING_CAR_TYPE → create`。  
v1 问题：静默 geocode 导致目的地偏差；已通过 `DidiLandmarks` 固定坐标与 POI 打分**临时缓解**，v2 确认流为长期方案。
