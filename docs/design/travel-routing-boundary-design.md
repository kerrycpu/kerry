# Travel 路由边界设计

> **状态**：已确认（2026-07-31）  
> **关联**：`travel-skill-design.md`、`skill-workflow-design.md`、`mcdonalds-mcp-integration-design.md`（只读 Query → chat 模式）

---

## 1. 问题

用户说「杭州到广东 8 月 12 日查车票」时：

1. `AgentMessageRouter` LLM 判为 `route=travel`（见 origin/destination 即误判）
2. 进入 `SkillExecutor.beginSkillFlow`，硬编码追问「游玩天数」
3. 总耗时 ~11s，仍未调用 `train_ticket` Tool
4. `ChatHandler` 从未执行

**根因**：Skill 与 Tool 边界模糊；Travel 无负向快路；旅游槽位逻辑泄漏到通用 `SkillExecutor`。

---

## 2. 产品边界（已确认）

| 用户意图 | 路径 | 示例 |
|---------|------|------|
| 单点查票 / 交通查询 | `chat` → `train_ticket` Tool | 「杭州到广东 8 月 12 日高铁票」 |
| 多步行程规划 | `travel` Skill | 「帮我规划去广东的行程」「做攻略玩 3 天」 |
| 无目的地推荐 | `travel` Skill | 「想出去玩不知道去哪」 |

**原则**：一个 Tool 能完成的，不进 Skill；路由层用**规则负向快路**优先于 LLM。

---

## 3. 方案

### 3.1 TravelIntent（规则解析）

新建 `agent/skill/travel/TravelIntent.java`：

- `isTrainOnlyQuery(msg)`：含车票/火车/高铁等词，且**无**规划/攻略/行程/旅游等词 → 单 Tool 查票
- `isTravelPlanningIntent(msg)`：含规划/攻略/行程/旅游/出去玩等 → 进 Travel Skill
- `isSingleMobilityQuery(msg)`：上述二者之一，或「A到B + 日期」且无规划意图 → **chat**

与麦当劳 `isReadOnlyQuery → chat` 同模式。

### 3.2 TravelRouteContributor 快路

`tryFastRoute`（会话 IDLE 时）：

```
isSingleMobilityQuery → RouteDecision.chat()
isTravelPlanningIntent → RouteDecision.travel()
否则 → empty（交 LLM）
```

`@Order(20)` 不变，在 McDonald/Didi 之后、LLM 之前执行。

### 3.3 LLM 路由 prompt 补充

在 `routingRulesSection` 增加反例：

- 「杭州到广东 8 月 12 日高铁票」→ **chat**（`train_ticket`），不是 travel

### 3.4 SkillExecutor 去旅游硬编码

`Skill` 接口新增：

```java
default List<String> missingSlotsToAsk(SkillContext ctx) {
    // 默认：仅 slotSchema 中 required 且为空的槽位
}
```

`TravelSkill` 覆盖：保留无目的地推荐时的批量追问；有目的地时**仅在规划意图**下问 date/duration，不再一律问「游玩天数」。

`beginSkillFlow` 改为调用 `skill.missingSlotsToAsk(ctx)`。

---

## 4. 非目标

- 不改 `AgentDispatcher` 统一路由总架构
- 不删 TravelSkill 内 `train_ticket` 可选步骤（规划流程仍查票）
- 本次不处理 `ScheduledJobStore` / 测试 PG 配置（另任务）

---

## 5. 验收

1. 「杭州到广东 8 月 12 日高铁票」→ `route=chat`，不触发 LLM 路由（快路）
2. 「帮我规划去广东的行程」→ `route=travel`
3. Travel Skill 有目的地 + 有 date，无「几天/规划」→ 直接确认，不问游玩天数
4. `SkillExecutorTest` 三类用例通过
5. 新增 `TravelIntentTest`、`AgentMessageRouterTest` 查票快路用例
