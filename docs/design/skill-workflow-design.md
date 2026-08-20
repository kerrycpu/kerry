# 遗留：SkillExecutor 步骤表（Travel 旧路径）

> **状态**：已被 **Capability / Workflow** 分层替代默认行为。  
> Travel 默认走 `TravelCapabilityExecutor`；滴滴 / 麦当劳 / Resume 是 **Workflow**，从来不是本文件里的 `Skill` 接口。  
> 本文仅描述 `SkillExecutor` + `TravelSkill` 回退路径（`agent.travel.capability-path=false`）。  
> 现行抽象见 `docs/design/agent-capability-workflow-design.md`、`docs/架构规范.md` 文首术语表。

---

## 1. 背景

### 问题
项目 LLM 通过 Function Calling 自由决定调用哪些工具，简单任务效果好，但复杂多步骤任务（如出行规划）存在不足：
- 步骤顺序不可控
- 无法做槽位提取和用户确认
- 缺少失败分级处理

### 方案
- 通用 Skill 框架：新增 Skill 只需实现接口，Spring 自动注册
- **TravelSkill**：车票 / 攻略 / 景点 / 天气 / 酒店 / 美食 / 路线（7 步，无打车）
- 语义匹配 + 关键词过滤触发
- 槽位提取 → 用户确认 → 分步执行 → **LLM 中控** → 汇总回复

---

## 2. 整体流程

```
用户消息
    │
    ▼
AgentDispatcher.dispatch()
    │
    ▼
SkillExecutor.tryHandle() ── 未命中 ──→ ChatHandler（Function Calling）
    │
    │ 命中（如 TravelSkill）
    ▼
Phase A: LLM 槽位提取
    ├─ 缺失必填/推荐信息 → 一次性反问
    └─ 齐全 → 发确认消息 → 等用户「确认」
    │
Phase B: 分步执行（for each step）
    ├─ 查车票前：TrainStationResolver（黔东南→凯里南）
    ├─ 查天气前：WeatherCityResolver（庐山→九江）
    ├─ toolRegistry.execute(step)
    ├─ OPTIONAL 失败 → 记录 + 继续；REQUIRED 失败 → 中断
    ├─ 车票/天气失败 → 自动重试一次（重新映射后）
    └─ LLM 中控判断下一步：CONTINUE | SKIP | FILL | ASK
    │
Phase C: LLM 汇总（summaryPrompt + 步骤结果）→ 回复用户
```

### 与 ChatHandler 的关系

| 场景 | 路径 |
|------|------|
| 「北京天气怎么样」 | ChatHandler → 单轮 Function Calling |
| 「帮我规划去黔东南的行程」 | SkillExecutor → TravelSkill 多步工作流 |
| Skill 执行中待补充 | `pendingConfirmations` 暂存上下文，下条消息继续 |

---

## 3. 核心组件

### 接口

```java
public interface Skill {
    String name();                              // "travel"
    String description();                       // embedding 语义匹配
    SlotSchema slotSchema();                    // 槽位定义
    List<SkillStep> steps(SkillContext ctx);    // 动态步骤（依赖槽位）
    String summaryPrompt(SkillContext ctx);     // 汇总模板
    default List<String> triggerKeywords() {}    // 可选关键词门槛
}

public record SkillStep(
    String name,              // "查车票"
    String toolName,          // "train_ticket" | "weather" | "llm" | ...
    String inputExpr,         // JSON 模板，支持占位符
    StepImportance importance // REQUIRED | OPTIONAL
) {}
```

### 占位符（SkillContext.resolve）

| 占位符 | 含义 |
|--------|------|
| `{slots.origin}` | 用户出发地 |
| `{slots.destination}` | 用户目的地 |
| `{slots.date}` | 出发日期 |
| `{weather_city}` | 查天气用行政城市（LLM 推断） |
| `{train_from}` | 查车票出发站（LLM 推断或 origin） |
| `{train_to}` | 查车票到达站（LLM 推断或 destination） |

### LLM 映射器

| 类 | 职责 | 示例 |
|----|------|------|
| `WeatherCityResolver` | 景区/山名 → 行政城市 | 千岛湖→淳安，庐山→九江 |
| `TrainStationResolver` | 州/地区/景区 → 12306 站名 | 黔东南→凯里南，武功山→萍乡北 |

两者均调用 `LlmClient`，`TrainStationResolver` 额外用 `StationRegistry` 校验站名。

### LLM 中控（每步执行后）

`SkillExecutor.askLlmToJudge()` 返回四种决策之一：

| 决策 | 行为 |
|------|------|
| `CONTINUE` | 执行下一步 |
| `SKIP` | 跳过下一步（参数不全或无需执行） |
| `FILL: key=value, ...` | 填入槽位后继续（如 `city=九江`、`train_to=凯里南`） |
| `ASK: 问题` | 暂停，等用户补充（**禁止**追问火车站/打车） |

### 步骤恢复

补全 `destination` 后步骤列表会重建（去掉「目的地推荐」）。恢复起点按**步骤名**而非下标，避免「查车票」被跳过：

```java
SkillExecutor.resolveStartIndex(steps, ctx)  // 找第一个未成功完成的步骤名
```

---

## 4. TravelSkill 定义（当前实现）

### 槽位

| key | 说明 | 必填 |
|-----|------|:--:|
| `origin` | 出发地 | ✓ |
| `destination` | 目的地（可空，触发推荐） | |
| `city` | 行政城市（景区由 LLM 推断） | |
| `date` | 出发日期 | |
| `duration` | 游玩天数 | |
| `budget` / `preference` / `companion` / `people` | 推荐与规划参考 | |

内部槽位（非 slotSchema，执行时写入）：`weather_city`、`train_from`、`train_to`。

### 步骤顺序

| # | 步骤 | 工具 | Importance | 说明 |
|---|------|------|:--:|------|
| 0 | 目的地推荐 | `llm` | REQUIRED | 仅 destination 为空时 |
| 1 | 查车票 | `train_ticket` | OPTIONAL | `{train_from}`→`{train_to}`，默认 G/D |
| 2 | 搜攻略 | `web_search` | OPTIONAL | |
| 3 | 搜景点 | `amap` | OPTIONAL | |
| 4 | 查天气 | `weather` | OPTIONAL | `{weather_city}`，在景点之后 |
| 5 | 搜酒店 | `amap` | OPTIONAL | |
| 6 | 搜美食 | `amap` | OPTIONAL | |
| 7 | 路线规划 | `amap` | OPTIONAL | |

**已移除**：预估打车（`didi`）步骤。

### 典型链路：黔东南

```
用户选「黔东南」
  → destination=黔东南
  → ensureTrainStationResolved: train_to=凯里南
  → 查车票: 杭州 → 凯里南（非「黔东南」）
  → 搜攻略 / 景点 ...
  → ensureWeatherCityResolved: weather_city=凯里（或周边行政城市）
  → 查天气 → 汇总
```

---

## 5. 消息流集成

集成点在 `AgentDispatcher`（非 ChatHandler 内部）：

```java
if (skillExecutor.tryHandle(userId, userMessage, client)) {
    return; // Skill 已接管
}
// 否则走 Handler 责任链
```

### 确认与补充

| 状态 | 触发 | 下一条消息 |
|------|------|-----------|
| `WAITING` | 槽位齐全，发确认 | 「确认」→ 执行；「取消」→ 放弃 |
| `WAITING_SUPPLEMENT` | LLM 中控 ASK 或缺槽位 | 提取槽位 / 推断火车站 → 继续执行 |
| 执行中补充完毕 | 已有 stepResults | **直接继续执行**，不再二次确认 |

---

## 6. 文件清单

```
agent/skill/
├── Skill.java
├── SkillStep.java
├── SkillContext.java
├── SlotSchema.java
├── SkillRegistry.java
├── SkillExecutor.java
├── WeatherCityResolver.java
├── TrainStationResolver.java
└── impl/
    └── TravelSkill.java

agent/AgentDispatcher.java          ← Skill 拦截入口

service/train/                      ← 12306 直连（Tool 底层）
├── TrainQueryService.java
├── StationRegistry.java
├── TrainTicketParser.java
└── impl/
    ├── Train12306DirectService.java
    └── Train12306ApiClient.java

agent/tool/impl/TrainTicketTool.java
```

---

## 7. 测试

| 测试类 | 覆盖 |
|--------|------|
| `SkillContextTest` | 占位符 `{weather_city}` / `{train_to}` |
| `WeatherCityResolverTest` | 景区→城市 LLM 映射 |
| `TrainStationResolverTest` | 地区→火车站 LLM 映射 + 站名校验 |
| `SkillExecutorResolveStartTest` | 步骤名恢复逻辑 |
| `SkillExecutorTest` | 匹配 / 确认 / 执行主流程 |

---

## 8. 后续扩展

- 新 Skill：实现 `Skill` 接口，放 `agent/skill/impl/`
- 新映射器：参考 `WeatherCityResolver`，放 `agent/skill/`
- 新 Tool：仍走 `agent/tool/impl/` + `service/`，Skill 步骤引用 toolName 即可
