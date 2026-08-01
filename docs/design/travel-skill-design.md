# TravelSkill 出行规划设计

> 本文档记录 TravelSkill 及关联解析器的设计决策，与 `skill-workflow-design.md` 互补。

---

## 1. 背景

用户通过自然语言请求出行规划（「帮我规划去黔东南玩」）。需要串联车票、攻略、地图、天气等多个 Tool，并处理：

- 用户未确定目的地 → 先推荐再规划
- 目的地是**州/地区/景区**而非 12306 站名或行政城市
- 中途补全 destination 后步骤列表变化
- 可选步骤失败不应阻断整体规划

---

## 2. 需求

### 功能
- 槽位：出发地、目的地、日期、天数、预算、偏好、同伴等
- 有目的地：查车票 → 攻略 → 景点 → 天气 → 酒店 → 美食 → 路线
- 无目的地：LLM 推荐 3–4 个候选，用户选定后继续
- 汇总：结构化行程回复（交通/天气/行程/美食/提示）

### 非功能
- 查车票/查天气失败可自动重试（映射修正后）
- 不向用户追问「哪个火车站」（系统自动推断）
- 不询问打车/滴滴

### 路由边界（2026-07-31）

| 场景 | 路径 |
|------|------|
| 单纯查票 / 「A到B+日期」 | `chat` → `train_ticket` Tool（**不进 Travel Skill**） |
| 多步规划 / 攻略 / 出去玩推荐 | `travel` Skill |

规则实现见 **`travel-routing-boundary-design.md`**（`TravelIntent` + `TravelRouteContributor` 快路）。
槽位反问逻辑在 `TravelSkill.missingSlotsToAsk`，不再硬编码于 `SkillExecutor`。

---

## 3. 关键技术决策

### 3.1 12306 直连 HTTP（非 MCP）

| 项 | 决策 |
|----|------|
| 原因 | 原 12306 MCP 的 `/otn/leftTicket/query` 已 404 |
| 实现 | `Train12306DirectService` + `queryG` 等官方接口 |
| 站名 | `StationRegistry` 懒加载 `station_name.js` |

配置见 `application.properties`：`train.enabled`、`train.http.*`、`train.station-js-url`。

### 3.2 TrainStationResolver

**问题**：用户说「黔东南」，12306 无此站，查票 `ok=false`，旧逻辑 LLM 中控 ASK 用户「哪个火车站」。

**方案**：
- 查车票**前**调用 `TrainStationResolver.resolveToStation(destination)`
- LLM 推断最近高铁枢纽站，用 `StationRegistry` 校验
- 写入内部槽位 `train_to`，步骤模板用 `{train_to}` 而非 `{slots.destination}`
- 失败后清空 `train_to` 重试；中控 prompt 禁止 ASK 火车站

**映射示例**：

| 用户目的地 | train_to |
|-----------|----------|
| 黔东南 | 凯里南 |
| 武功山 | 萍乡北 |
| 黄山 | 黄山北 |
| 凯里南 | 凯里南（已是站名，跳过 LLM） |

### 3.3 WeatherCityResolver

**问题**：景区名查天气 API 失败（如「庐山」）。

**方案**：
- 查天气**前**调用 `WeatherCityResolver.resolve(destination, city)`
- 写入 `weather_city` 槽位，模板用 `{weather_city}`
- 查天气放在「搜景点」之后，便于中控 FILL `city`

**映射示例**：千岛湖→淳安，庐山→九江，莫干山→德清。

### 3.4 步骤恢复与 destination 变更

补全 `destination` 时：
1. `setResumeFromStep(0)`，清空 `train_to` / `train_from`
2. `steps(ctx)` 重建（去掉「目的地推荐」）
3. `resolveStartIndex` 按**步骤名**找首个未完成步骤，防止下标错位跳过「查车票」

### 3.5 执行中补充

用户在 ASK 后回复「最近的火车站」等模糊答案：
- `extractSlotsFromAnswer` 可能提取为空
- 若问题含「火车/车站」，调用 `TrainStationResolver` 自动推断
- 若已有 `stepResults`，补充后直接 `executeAndReply`，无需再次确认

---

## 4. 数据流

```mermaid
sequenceDiagram
    participant U as 用户
    participant SE as SkillExecutor
    participant TS as TrainStationResolver
    participant WC as WeatherCityResolver
    participant TR as ToolRegistry

    U->>SE: 想去黔东南
    SE->>SE: destination=黔东南
    SE->>TS: resolveToStation(黔东南)
    TS-->>SE: train_to=凯里南
    SE->>TR: train_ticket(杭州, 凯里南, date)
    TR-->>SE: 余票列表
    SE->>TR: web_search / amap ...
    SE->>WC: resolve(黔东南, city)
    WC-->>SE: weather_city=凯里
    SE->>TR: weather(凯里)
    SE->>U: 汇总行程
```

---

## 5. 涉及文件

| 文件 | 变更 |
|------|------|
| `TravelSkill.java` | 7 步顺序；车票用 `{train_from}`/`{train_to}`；移除 didi |
| `SkillExecutor.java` | 映射调用、重试、中控指引、补充推断 |
| `SkillContext.java` | `trainFromStation()` / `trainToStation()` 占位符 |
| `TrainStationResolver.java` | 新增 |
| `WeatherCityResolver.java` | 已有 |
| `service/train/*` | 12306 直连实现 |

---

## 6. 风险与后续

| 风险 | 缓解 |
|------|------|
| LLM 站名推断错误 | `StationRegistry` 校验；失败后重试一次 |
| 12306 接口变更 | 隔离在 `Train12306ApiClient` |
| 首次查票仍走全量车次 | 默认 `train_type=GD` 减少 LLM 二次筛选 |

**可选优化**：Function Calling 路径的单次查票也接入 `TrainStationResolver`（当前仅 Skill 路径）。
