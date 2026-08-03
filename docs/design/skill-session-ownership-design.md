# Skill 会话归属（SSO）设计

> 状态：**部分被替代**（2026-08-03）  
> **判定权**：见新规范 `docs/design/llm-first-skill-turn-design.md`（LLM-First + 硬格式例外）。  
> 本文仍描述状态机与 clear/NEW 语义；**「规则续聊表优先」已废弃**，改为 LLM 裁决 step_match / exit / switch。

## 1. 问题

无状态 LLM 路由压在有状态 Skill FSM 之上，再叠加 Chat `skill_invoke` 后门，导致：

- 误进 Skill / 进了出不来
- 流程内追问被当成新开单（丢起终点）
- 续聊快路过窄，「确认」「快车」「没有车型吗」落到 LLM/clear/空 estimate

## 2. 契约

| 转移 | 含义 | 决策者 |
|------|------|--------|
| CONTINUE | 本轮仍属当前 Skill | **规则表优先**，未命中再 LLM |
| NEW（同 Skill 新开） | 静默替换：clear 当前 + ENTER | 新开信号表优先，再 LLM |
| SWITCH | 切到另一 Skill（可挂起） | LLM + 显式话术 |
| EXIT | 取消 / 明确结束 | 规则词 + LLM |
| ENTER | 仅 IDLE（或 NEW）开新流程 | 规则 / LLM；禁止 active 时空槽重开 |

### 硬约束

1. Active：`IDLE`/`DONE` 不算；Travel 以 pending 为准（三处定义一致）。
2. State-first：active 时先判 **NEW**，再 `tryContinueFastRoute` 续聊，再 LLM。
3. Clear：`continue_*` 不得 clear 自己；**NEW** 必须 `clear_当前=true`（静默替换，提示「已结束上一单…」）。
4. Chat 双入口：active 同 Skill 的开新单 action → 转 continue，且必须带用户原文（与 NEW 快路互补）。
5. RouteContext 含槽位摘要（滴滴起终点等）。
6. 滴滴沙箱无车型 → `ESTIMATE_LIMITED`，不用 `DONE` 假装结束。

### 新开信号（摘要）

- 显式换单：`重新` / `换一单` / `重新打车` / `重新点餐` / `改成规划…`
- 滴滴：叫车意图 + 新路线（如「帮我叫个车去机场」）
- 麦当劳：显式重新点餐，或 SCENE 阶段明确新品点餐
- Travel：显式重新规划 / 「改成规划去上海玩三天」
- 短答 `确认` / `快车` / `外送` / `1` **永不**判 NEW

### 关闭续聊表（滴滴确认态）

`WAITING_LOCATION_CONFIRM` 仅白名单 CONTINUE（确认/取消叫车/改点/短句地名）；未命中 YIELD；明确点餐 → SWITCH 麦当劳且 `clear_didi=false`。详见 `docs/design/didi-closed-continue-table-design.md`。

### 双 Skill 同时 active

挂起滴滴后点餐时，两会话可同时 active。「外送/到店」不得被滴滴当地名 CONTINUE；麦当劳关闭表命中时滴滴必须让出；`WAITING_SCENE` 短答禁止 `mcdonaldsNew`（避免「已结束上一单」重开）。

## 3. 滴滴状态（增量）

| 状态 | 含义 |
|------|------|
| WAITING_LOCATION_CONFIRM | 等确认上下车点 |
| WAITING_CAR_TYPE | 估价后等选车型 |
| WAITING_ORDER_CONFIRM | 已选车型，等确认订单后下单 |
| ESTIMATE_LIMITED | 估价成功但环境不支持选车下单；可追问/改点/取消 |
| WAITING_CANCEL_CONFIRM | 等确认取消订单 |
| DONE / IDLE | 非 active |

## 4. 反例（验收）

- 确认行程后问「没有车型选择吗」→ 留在会话解释，不问出发地
- 说「快车」→ 选车或说明限制，不问出发地目的地
- 「取消叫车」→ EXIT
- Travel pending 时无关短句不静默清 pending；取消词可 EXIT
- 滴滴下单后说「取消订单」/「嘀嘀打车取消订单」→ didi CANCEL，不进麦当劳
- 无滴滴可取消单时裸「取消订单」→ mcdonalds QUERY_ORDER（绑定用户）
