# 滴滴选车后订单确认设计

> 状态：**已确认**（2026-08-03）  
> 关联：`docs/design/didi-ride-skill-design.md`、`DidiSkillExecutor`、`DidiRideSession`

## 1. 目标

选车型后增加一层订单信息核验，用户确认后才调用 `create`。

## 2. 已确认决策

| 项 | 决策 |
|----|------|
| 状态 | 新增 `WAITING_ORDER_CONFIRM` |
| 确认后 | 才 `create` |
| 说车型名 | 更新 `carType`，停留确认态并重发卡片 |
| 「换车型 / 重选」 | 清 `carType`，回 `WAITING_CAR_TYPE` |
| 「取消叫车」 | 清估价暂存 → `DONE` |
| 卡片内容 | 出发地、目的地、城市（有则）、车型、估价（可解析则显示） |
| `ESTIMATE_LIMITED` | 不加确认层 |

## 3. 状态转移

```
WAITING_CAR_TYPE
  → [车型名] → WAITING_ORDER_CONFIRM（展示确认卡片，不下单）

WAITING_ORDER_CONFIRM
  → [确认] → create → DONE
  → [车型名] → 更新 carType，再展示确认卡片
  → [换车型/重选] → WAITING_CAR_TYPE
  → [取消叫车] → 清暂存 → DONE
  → [改点] → 沿用现有改点/重新估价
```

## 4. 实现要点

- `PendingDidiRide` 增加 `pricesByName`（估价文案解析或 API 写入）
- `DidiIntent.isActiveFlowReply` / `shouldHandle` 覆盖确认态
- 「确认」在确认态表示下单（与地点确认、取消确认靠状态区分）
- 下单失败：回 `WAITING_CAR_TYPE`，提示重选或取消

## 5. 验收

- 选「快车」→ 出现确认卡片，无 create 调用
- 「确认」→ create，状态 DONE
- 「专车」→ 卡片车型变为专车，仍无 create
- 「换车型」→ 回到选车提示
- 「取消叫车」→ 结束本单
