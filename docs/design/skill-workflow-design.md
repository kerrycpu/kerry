# Skill 工作流框架设计

## 1. 背景

### 当前状况
项目 LLM 通过 Function Calling 自由决定调用哪些工具，简单任务效果好，但复杂多步骤任务（如出行规划）存在不足：
- 步骤顺序不可控（LLM 可能先查酒店再查天气）
- 无法做槽位提取和用户确认
- 缺少失败分级处理（关键步骤失败应中断，次要步骤可跳过）

### 预期结果
- 通用 Skill 框架：新增 Skill 只需实现接口，无需改动框架代码
- TravelSkill 作为第一个示例：覆盖天气/车票/攻略/地图/打车 7 个工具
- 语义匹配触发：用户自然语言意图自动匹配到对应 Skill
- 槽位提取 + 用户确认 + 分步执行 + LLM 汇总

---

## 2. 架构设计

### 整体流程

```
用户消息
    │
    ▼
AgentDispatcher.dispatch()
    │
    ▼
SkillMatcher.match(userMessage) ── 未命中 ──→ ChatHandler (现有流程)
    │
    │ 命中
    ▼
SkillExecutor.execute(skill, userId, userMessage)
    │
    ├─ Phase A: 槽位提取 (LLM)
    │     └─ 发确认消息 → 等用户回复
    │
    ├─ Phase B: 分步执行
    │     ├─ Step 1: tool_call → result
    │     ├─ Step 2: tool_call → result (REQUIRED 失败则中断)
    │     ├─ Step 3: tool_call → result (OPTIONAL 失败则跳过)
    │     └─ ...
    │
    └─ Phase C: LLM 汇总
          └─ 所有结果 + 模板 → 自然语言回复
```

### 核心接口

```java
public interface Skill {
    String name();                    // "travel"
    String description();             // 语义匹配用
    SlotSchema slotSchema();          // 槽位定义
    List<SkillStep> steps(SkillContext ctx); // 动态生成步骤（可用槽位值）
    String summaryPrompt(SkillContext ctx);  // LLM 汇总模板
}

public record SkillStep(
    String name,           // "查天气"
    String toolName,       // "weather" | "amap" | "web_search" | "train_ticket"
    String inputExpr,      // 输入表达式："查询{slots.city}天气"
    StepImportance importance // REQUIRED | OPTIONAL
) {}
```

### 组件关系

```
SkillRegistry ─── 持有 List<Skill> + 预计算 embedding
     │
     ├──→ SkillMatcher ── embed message → cosine similarity → best match
     │
     └──→ SkillExecutor
              │
              ├── SlotExtractor (LLM 提取结构化槽位)
              ├── ToolRegistry (调用工具)
              ├── LlmClient (槽位提取 + 最终汇总)
              └── ReplyService (发送确认消息和最终回复)
```

---

## 3. 执行引擎详解

### Phase A: 槽位提取

```
LLM Prompt:
  从用户消息中提取以下槽位：
  {origin, destination, date, people}
  用户消息：{userMessage}
  
  → JSON: {"origin":"北京","destination":"上海","date":"2026-07-30","people":"1"}
```

### Phase B: 分步执行

```
for each step in skill.steps():
    input = resolveTemplate(step.inputExpr, slots, previousResults)
    result = toolRegistry.execute(step.toolName, userId, input)
    
    if result.isFailure() && step.importance == REQUIRED:
        return abort("步骤「{step.name}」失败：{result.error}")
    if result.isFailure() && step.importance == OPTIONAL:
        log.warn + continue
```

### Phase C: LLM 汇总

```
Prompt = skill.summaryPrompt(ctx) + 所有步骤结果
  → LLM 生成自然语言回复
```

---

## 4. TravelSkill 定义

### 槽位

```json
{
  "origin": "出发地",
  "destination": "目的地", 
  "date": "出发日期",
  "duration": "天数",
  "people": "人数"
}
```

### 步骤

| Step | 工具 | 说明 | Importance |
|------|------|------|:--:|
| 查天气 | `weather` | 目的地天气 | REQUIRED |
| 查车票 | `train_ticket` | 火车票余票/价格 | REQUIRED |
| 搜攻略 | `web_search` | 目的地旅游攻略 | OPTIONAL |
| 搜景点 | `amap(search)` | 景点/地标搜索 | OPTIONAL |
| 搜酒店 | `amap(search)` | 住宿搜索 | OPTIONAL |
| 搜美食 | `amap(search)` | 当地美食 | OPTIONAL |
| 路线规划 | `amap(route)` | 景点间路线 | OPTIONAL |
| 预估打车 | `didi` | 滴滴 MCP 价格/时间 | OPTIONAL |

---

## 5. 消息流程集成

在 `ChatHandler.handleMessage()` 之前加 `SkillInterceptor`：

```java
// AgentDispatcher 或独立拦截器
SkillMatchResult match = skillExecutor.tryMatch(userMessage);
if (match != null) {
    skillExecutor.handle(userId, userMessage, ctx.getClient(), match);
    return; // Skill 接管，不走 ChatHandler
}
// 否则走正常流程
chatHandler.handle(ctx);
```

### 确认等待机制

```
第1轮消息: "帮我规划北京到上海的行程"
  → SkillExecutor: 提取槽位 → 存 SkillContext(状态=CONFIRMING)
  → 回复: "查到北京→上海，7月30日出发，对吗？"

第2轮消息: "对" / "确认"
  → SkillExecutor: 检查是否有待确认的 SkillContext
  → 匹配确认意图 → 执行步骤 → 汇总回复
```

---

## 6. 实施计划

### Phase 1：数据模型
- `Skill.java` 接口
- `SkillStep.java` record
- `SkillContext.java` 执行上下文
- `SlotSchema.java` 槽位定义

### Phase 2：注册与匹配
- `SkillRegistry.java` 注册中心 + embedding 预计算
- `SkillMatcher.java` 语义匹配

### Phase 3：执行引擎
- `SkillExecutor.java` 槽位提取 → 确认 → 执行 → 汇总

### Phase 4：TravelSkill
- `TravelSkill.java` 第一个 Skill 实现

### Phase 5：消息流集成
- `AgentDispatcher` 或 `ChatHandler` 集成 Skill 拦截

### Phase 6：滴滴 MCP 工具
- `DidiTool.java` 占位实现（预留接口，等 MCP 端点就绪）

### Phase 7：测试
- `SkillMatcherTest`
- `SkillExecutorTest`
- `TravelSkillTest`

---

## 7. 文件清单

```
新增：
agent/skill/
├── Skill.java
├── SkillStep.java
├── SkillContext.java
├── SlotSchema.java
├── SkillRegistry.java
├── SkillMatcher.java (可合并到 Registry)
├── SkillExecutor.java
└── impl/
    └── TravelSkill.java

agent/tool/impl/
└── DidiTool.java (占位)

修改：
agent/AgentDispatcher.java (集成 Skill 拦截)
agent/handler/impl/ChatHandler.java (可能调整)
```
