# 滴滴确认态：关闭续聊表（Closed Continue）设计

> 状态：**已确认**（2026-08-03）  
> 关联：SSO `docs/design/skill-session-ownership-design.md`、`DidiIntent`、`DidiSkillExecutor`、`DidiRouteContributor`

## 1. 问题（根因）

Skill 是**可中断的多步流程**，不是监狱。SSO 契约是：

| 转移 | 含义 |
|------|------|
| CONTINUE | 明确回答当前问题 |
| SWITCH | 换 Skill（可挂起当前） |
| EXIT / NEW | 取消或同 Skill 重开 |

实现却把 `WAITING_LOCATION_CONFIRM` 做成了**默认吞消息**（长度兜底 / 失败再刷同一张确认卡），导致：

- 表太窄 → 改点进不来，死循环提示  
- 表太宽 → 点餐也被吞，重复确认卡  

补排除词只是症状修补。

## 2. 原则

1. **关闭续聊表**：每个 `WAITING_*` 只允许白名单 CONTINUE；未命中 → **YIELD**（不 `continue_didi`）。  
2. **禁止默认重解 POI**：只有明确改点 / 短句地名才 `resolve_poi`。  
3. **改点确定性**：规则抽槽优先，不依赖 LLM；带 `Classification` 进估价。  
4. **明确他域 → SWITCH 快路**：点餐等 `mcdonalds` 且 `clear_didi_session=false`（挂起，由麦当劳 `maybeSuspendOtherSkills` 压栈）。  
5. **短句地名**：确认态下默认改**下车点**（与改点口语一致）。

## 3. `WAITING_LOCATION_CONFIRM` 白名单

| 分类 | 示例 | 动作 |
|------|------|------|
| CONFIRM | 确认 / 好的 / 对 | 估价 |
| ABORT | 取消叫车 / 算了 | EXIT |
| CORRECT | 下车点改为杭州西 / 上车改成城站 | 规则抽槽 → 重 resolve |
| PLACE | 杭州西 / 萧山机场（短句地名） | 当新下车点 → 重 resolve |
| 其他 | 点个麦辣鸡腿堡 / 今天天气 | **不 CONTINUE** → 路由 SWITCH/LLM |

`isActiveFlowReply` ≡ 仅前四类为 true。禁止 `length >= 4` 等开放兜底。

## 4. 路由

`DidiRouteContributor.tryContinueFastRoute` 顺序：

1. 查单/取消订单 → `continue_didi`（或对应意图）  
2. 新开打车 → `didiNewEstimate`  
3. **明确麦当劳意图** → `RouteDecision.mcdonalds(...)`，`clear_didi=false`  
4. **明确旅游规划** → `travel()`，`clear_didi=false`  
5. `isActiveFlowReply` → `continue_didi`  
6. 否则 empty → LLM（SWITCH / EXIT / chat）

## 5. Executor

`handleLocationConfirm` 按分类分支；未分类消息若仍被误派发：只提示白名单话术，**绝不**用旧起终点重解 POI。

## 6. 验收

- 「下车点改为杭州西」→ 新确认卡（杭州西站）  
- 「点个麦辣鸡腿堡」→ 进麦当劳，滴滴会话保留/挂起，**不**重复确认卡  
- 「确认」→ 估价  
- 「取消叫车」→ EXIT  
- 无关短句不静默 clear；由 LLM 裁决

## 7. 非目标（本轮）

- 完整挂起栈 UX（「点餐结束是否继续叫车」提示可沿用现有 pop）  
- Travel/MCD 各状态关闭表统一改造（可后续对称推广）  
- POI「机场」≠「机场路门店」排序
