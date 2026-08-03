# 非遗文化探索 Agent（Culture Domain）设计

> 状态：**一期实现已落地**（2026-08-03）  
> 实现计划：`docs/design/culture-agent-plan.md`  
> 一期范围：**B — 文本讲解 + 图片识别**（不做兴趣推荐、不做 Travel↔Culture 协作）  
> 关联：`agent-capability-workflow-design.md`、`multi-agent-platform-design.md`、`架构规范.md`  
> 原则：Culture = **探索型领域能力集**，不是固定 Workflow / Skill 流水线。

---

## 1. 目标与非目标

### 1.1 目标（一期）

1. Master 能把非遗/传统文化相关意图派到 **Culture Domain**（逻辑子 Agent）。  
2. Culture 按本轮意图调用 0..N 个 Capability（讲解 / 识图 / 条目检索），**无强制问答步骤链**。  
3. 文本：「介绍苏绣」「讲讲敦煌」→ 结构化要点 + 故事化讲解。  
4. 图片：脸谱 / 剪纸 / 青花瓷等 → 复用现有视觉描述 → 文化讲解。  
5. Culture 进行中用户要打车/点餐 → Master 切换 Workflow，Culture 不得吞消息。

### 1.2 非目标（一期）

- 长期兴趣推荐 / 用户画像写入（二期）。  
- Travel + Culture 联合「西安文旅」编排（二期）。  
- 独立 Culture 进程或多模型服务。  
- 必须依赖大容量 RAG 才能上线（允许搜索降级；`agent.rag.enabled` 可仍为 false）。  
- 把 Culture 做成 `SkillExecutor` 固定步骤表。

---

## 2. 在现有架构中的位置

```text
用户消息 / 图文
    │
    ▼
Master Agent（AgentDispatcher + AgentMessageRouter + SSO）
    │  裁决：culture | continue_culture | travel | didi | mcdonalds | chat | …
    │
    ├─ Culture Domain（新增，与 Travel 同级）
    │     CultureCapabilityPlanner → CultureCapabilityExecutor
    │         → Tool / ImageFlow /（可选）RAG / web_search
    │
    ├─ Travel Domain（已有 Capability 路径）
    ├─ Workflow：DiDi / McDonalds
    └─ Chat 兜底
```

| 概念 | Culture 侧含义 |
|------|----------------|
| Master | 是否进入/续聊/退出 Culture |
| Culture Agent | 本轮选哪些 Capability（Planner） |
| Capability（文档中曾称 Culture Skill） | `explain` / `identify` / `lookup` |
| Tool | 检索、搜索、视觉分析 |
| Memory | 一期仅短期对话；偏好记忆二期 |

Travel 已升为 Capability 路径；Culture **镜像该形态**，不走旧 `TravelSkill` 式流水线。

---

## 3. Capability 清单（一期）

| Capability | 职责 | 输入 | 输出 | 底层 |
|------------|------|------|------|------|
| `EXPLAIN` | 故事化 + 结构化讲解 | 主题名 / 上轮 identify 结果 | 面向用户的讲解文本 | LLM + lookup/search 上下文 |
| `IDENTIFY` | 从图/视觉描述识别文化对象 | 图片字节或已有 visualDesc | 候选名称、门类、置信说明 | `ImageFlowService` + LLM 结构化 |
| `LOOKUP` | 结构化条目检索 | 名称 / 别名 | `HeritageEntry` 或空 | 本地种子库 →（可选）RAG → 空则交给 search |

组合规则（Planner 决定，非硬编码全局流程）：

- 纯文本介绍 → `[LOOKUP?, EXPLAIN]`  
- 纯图或「这是什么」+ 图 → `[IDENTIFY, EXPLAIN]`  
- 已知名称仅要百科式要点 → `[LOOKUP, EXPLAIN]` 或仅 `EXPLAIN`  

缺参时：Capability 返回 `need_slot`（如主题不明）由 Executor/Agent **追问一句**，不进入多步菜单树。

---

## 4. 类与接口设计

### 4.1 包落点

```text
agent/skill/culture/
  CultureCapability.java          // enum
  CultureTaskContext.java         // 会话轻量上下文
  CultureTaskStore.java           // 按 userId 存取
  CulturePlan.java                // 本轮规划结果
  CultureCapabilityPlanner.java   // 规则 + LLM 兜底
  CultureCapabilityExecutor.java  // 执行 + 回复
  HeritageEntry.java              // 结构化条目 record

agent/routing/contributor/
  CultureRouteContributor.java    // 实现 SkillRouteContributor

agent/tool/impl/（可选一期）
  CultureLookupTool.java          // 薄封装，供 FC 或 Executor 直调

service/culture/（可选）
  HeritageCatalogService.java     // 种子 JSON/资源文件加载与按名查找
```

视觉：**不新增**视觉服务，复用 `ImageFlowService.analyzeImage` / 已有 pending 图描述。

### 4.2 核心类型（草图）

```java
public enum CultureCapability {
    EXPLAIN, IDENTIFY, LOOKUP
}

/** @param topic 当前主题；@param lastVisualDesc 最近识图描述；@param pendingAsk 追问类型 */
public record CultureTaskContext(
        String topic,
        String category,
        String lastVisualDesc,
        String pendingAsk,
        long updatedAtMillis) { … }

public record CulturePlan(
        List<CultureCapability> capabilities,
        String topic,
        String askUser,          // 非空则本轮只追问
        String visualDesc) { … }

public record HeritageEntry(
        String name,
        String category,
        String region,
        String history,
        String features,
        String process,
        String culture,
        String related,
        String modern) { … }
```

### 4.3 Planner / Executor 职责

| 类 | 负责 | 不负责 |
|----|------|--------|
| `CultureCapabilityPlanner` | 从用户话 + TaskContext 产出 `CulturePlan` | 调第三方 HTTP、写死多轮剧本 |
| `CultureCapabilityExecutor` | 按 plan 调能力、拼最终回复、`ReplyService` 出口 | 决定「该不该进 Culture」（归 Router） |
| `CultureRouteContributor` | fast/LLM 路由文案、dispatch 到 Executor | 业务讲解逻辑 |

### 4.4 路由扩展

`AgentRoute` 增加：

- `CULTURE`
- `CONTINUE_CULTURE`

`RouteDecision` 增加工厂方法：`culture()` / `continueCulture()`。

LLM 路由 JSON 的 `route` 枚举扩展：`culture` | `continue_culture`。

`RouteContext` 增加 Culture 挂起摘要（与 Travel 类似）：`culturePending`、`culturePendingQuestion`、最近 `topic`（供 Step Card / 续聊）。

特性开关（建议）：

```properties
agent.culture.capability-path=true
```

关闭时走 Chat 兜底（不进半成品 Culture）。

---

## 5. 数据结构

### 5.1 知识条目（RAG / 种子库统一 schema）

```yaml
name: 苏绣
aliases: [苏州刺绣]
category: 传统技艺
region: 江苏苏州
history: …
features: …
process: …
culture: …
related: [顾绣, 湘绣]
modern: …
```

向量化字段建议（RAG 开启时）：`name + category + region + history + features + culture`。  
一期可先用 **classpath 种子 JSON 列表** + 精确/模糊匹配，不强制 pgvector。

### 5.2 讲解输出结构（提示词约束，非强制 JSON 回用户）

面向用户的中文回复建议包含（可缺省）：

1. 名称与门类  
2. 地域  
3. 历史背景（短）  
4. 特点 / 工艺  
5. 文化意义或故事  
6. （可选）现代发展  

识图场景额外：先一句「这更接近××」+ 依据（颜色、纹样等），避免假装 100% 确定。

---

## 6. 调用流程

### 6.1 文本讲解

```mermaid
sequenceDiagram
  participant U as 用户
  participant M as Master/Router
  participant P as CulturePlanner
  participant E as CultureExecutor
  participant L as Lookup/Search
  participant LLM as LlmClient

  U->>M: 介绍一下苏绣
  M->>M: route=culture
  M->>E: dispatch
  E->>P: plan(text, ctx)
  P-->>E: caps=[LOOKUP,EXPLAIN] topic=苏绣
  E->>L: lookup(苏绣)
  alt 命中条目
    L-->>E: HeritageEntry
  else 未命中
    E->>L: web_search 降级
  end
  E->>LLM: 故事化润色(条目/搜索)
  LLM-->>E: 讲解文本
  E->>U: ReplyService 回复
```

### 6.2 图片识别 + 讲解

```mermaid
sequenceDiagram
  participant U as 用户
  participant CH as ChatHandler/接入
  participant IMG as ImageFlowService
  participant M as Master/Router
  participant E as CultureExecutor
  participant LLM as LlmClient

  U->>CH: 图片(+可选「这是什么」)
  CH->>IMG: analyzeImage
  IMG-->>CH: visualDesc
  Note over CH,M: 图文合并后进入 Dispatcher；或 Culture 专路径读取 visualDesc
  M->>M: route=culture（或 continue）
  M->>E: dispatch(text, visualDesc)
  E->>E: IDENTIFY → 候选主题
  E->>E: LOOKUP?/EXPLAIN
  E->>LLM: 结合 visualDesc + 条目
  LLM-->>E: 讲解
  E->>U: 回复
```

**接入注意（实现时二选一，设计偏好 A）：**

- **A（推荐）**：纯图且视觉描述含强文化信号，或用户话含非遗意图 → Router 判 `culture`；`CultureExecutor` 从 `ContextMemory` / 请求附件取图或 visualDesc。  
- **B**：仍走 ChatHandler 识图，再二次路由 —— 易重复调视觉，不推荐。

### 6.3 换话题到 Workflow

```mermaid
sequenceDiagram
  participant U as 用户
  participant M as Master
  participant C as Culture
  participant D as DiDi Workflow

  U->>M: （Culture 进行中）帮我叫车
  M->>M: LLM-First → didi（非 continue_culture）
  M->>C: 可选：挂起/清空 Culture Task
  M->>D: enter didi
```

---

## 7. 与图片链路的边界

| 场景 | 行为 |
|------|------|
| 纯风景照 + 无文化意图 | Chat / 通用视觉，不进 Culture |
| 脸谱/刺绣等 + 「这是什么」 | Culture IDENTIFY+EXPLAIN |
| 桌面端图文同发 | 单轮完成（与 `desktop-media-voice-design` 一致） |
| 微信纯图等待下一句 | 沿用 `ImageFlowService` 暂存；下一句若属文化意图则 Culture 消费 pending |

---

## 8. RAG 策略（一期务实）

| 阶段 | 行为 |
|------|------|
| 种子库命中 | 优先作为 EXPLAIN 上下文 |
| 未命中且 `agent.rag.enabled=true` | 语义检索非遗库 |
| 仍空 | `web_search` + LLM，并在语气上标明「综合公开资料」 |
| RAG 总开关关闭 | 跳过向量检索，不阻塞 Culture |

二期再谈：条目批量入库、精排、馆方语料。

---

## 9. 测试策略（实现阶段）

| 测试 | 断言 |
|------|------|
| `CultureCapabilityPlannerTest` | 「介绍苏绣」→ EXPLAIN（±LOOKUP）；「帮我叫车」不由 Planner 吞掉（路由层测） |
| `CultureCapabilityExecutorTest` | lookup 命中时回复含门类/地域要点；未命中走降级路径 |
| `CultureRouteContributor` / Router 单测 | `culture` / `continue_culture` 解析；与 travel/didi 不互抢（用例表） |
| 可选集成 | 样例脸谱图 fixture → identify 非空主题 |

---

## 10. 实现分期（仅规划，本文不施工）

| 步 | 内容 |
|----|------|
| C0 | 本文定稿（当前） |
| C1 | 路由 + TaskStore + Planner/Executor 骨架 + 种子 LOOKUP + EXPLAIN |
| C2 | IDENTIFY 接入 ImageFlow；图文验收 |
| C3 | 可选 CultureLookupTool；RAG 适配（开关打开时） |
| C4 | 二期：偏好记忆、Travel 协作 |

---

## 11. 风险

| 风险 | 缓解 |
|------|------|
| 识图误判成非遗 | 低置信时说「可能是…」；非文化图回退 Chat |
| 与 Travel「文化体验」抢路由 | 路由提示：纯文旅行程归 travel；纯非遗知识/识图归 culture；交叉二期 |
| 讲解空泛 | 提示词强制结构；有条目必须引用条目字段 |
| 双通道图片重复分析 | 优先消费已有 visualDesc |

---

## 12. 验收清单（一期 B）

- [ ] 「介绍一下苏绣」→ Culture，含结构化要点 + 故事感；不进出行菜单  
- [ ] 上传京剧脸谱（或同等 fixture）→ 识别门类并讲解色彩/含义（允许「更接近」表述）  
- [ ] Culture 进行中「帮我叫车」→ DiDi，不继续非遗追问  
- [ ] `agent.culture.capability-path=false` 时可回退、不破坏现网  
- [ ] 无大 RAG 时仍可用（种子或搜索降级）

---

## 13. 审阅记录

| 日期 | 结论 |
|------|------|
| 2026-08-03 | 一期范围确认 **B**；接法确认 **镜像 Travel Capability**；用户确认可写本文档 |

实现前需再开实现计划（`writing-plans` / `docs/design/culture-agent-plan.md`），**未批准前不改业务代码**。
