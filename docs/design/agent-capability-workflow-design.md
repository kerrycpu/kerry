# Agent / Capability / Workflow 分层改造设计

> 状态：**B1 已落地（Capability 路径默认开启）**（2026-08-03）  
> 决策：方案 **B — 分域演进**  
> 实现计划：`docs/design/agent-capability-workflow-plan.md`  
> 关联：`multi-agent-platform-design.md`、`llm-first-skill-turn-design.md`、`travel-skill-v3-modes-design.md`、`skill-session-ownership-design.md`、`架构规范.md`  
> 动机：当前痛点不是「某处 if 写错」，而是 **Skill 被实现成固定业务流程**，Agent 无法自由组合能力；LLM-First 只是给笼子换了更聪明的门卫。

---

## 1. 问题定性

### 1.1 错误抽象

当前实现里，「Skill」≈ **持有状态的任务执行器**：

| 现名 | 实际行为 |
|------|----------|
| `TravelSkill` + `SkillExecutor` | 槽位 → 菜单 → 固定/半固定步骤表 → LLM 中控 CONTINUE |
| `DidiSkillExecutor` | 打车 FSM（估价→选车→确认→下单） |
| `McDonaldsSkillExecutor` | 点餐/绑定 FSM |
| `AgentMessageRouter` | 决定进哪个笼子；LLM-First 后决定是否续聊笼子 |

后果：

1. **意图与流程强绑定**：进了 Travel 就倾向把后续话塞进「旅游任务未完成」。  
2. **Skill 决定问什么、下一步做什么**：本应由 Agent 决定。  
3. **复杂状态锁在 Skill 内**：换话题 / 插一句天气 / 取消另一单，都要和状态机抢消息。  
4. 补丁（关键词、SSO、LLM-First、capabilities csv）只能缓解，**拆不掉笼子**。

### 1.2 正确抽象

| 概念 | 职责 | 不负责 |
|------|------|--------|
| **Agent**（Master，一期可与调度合一） | 理解意图、规划要调哪些能力、换话题/挂起/退出 | 不直接调第三方 HTTP |
| **Capability（领域能力）** | 提供可单点调用的领域动作（查天气、查票、搜景点…） | 不强制「整单任务」步骤顺序 |
| **Workflow（交易流程）** | 强约束业务步骤（打车、点餐） | 不决定「用户要不要打车」 |
| **Tool / MCP** | 外部执行 | 不管用户意图 |

一句话：

> **Capability 不决定「要不要做」；Agent 决定；Workflow 只约束「怎么合规做完」。**

---

## 2. 目标与非目标

### 目标（方案 B）

1. **Travel 先从流水线改为能力集**：天气 / 车票 / 攻略 / 景点 / 酒店 / 美食 / 路线均可被 Agent **单点或组合**调用，无强制全套步骤。  
2. **任务上下文上收 Agent**：`task`、城市、天数等由会话级 TaskContext 保存；Capability 无「当前步骤锁死」。  
3. **滴滴 / 麦当劳保留 Workflow**，但 **进入 / 退出 / 换话题** 归 Agent（延续并强化 LLM-First 裁决）；Workflow 内只执行合法 action。  
4. **与现有分层兼容**：Tool 仍在 `agent/tool` + `service/`；不跨层调第三方 API。  
5. 写出可验收的反例：  
   - 「国庆北京5天」→ 菜单选「3」→ 只查票，失败时说清原因，不跑攻略/酒店。  
   - Travel 进行中问「杭州下雨吗」→ 只调天气能力，不问出行人数。  
   - 点餐中「取消」≠ 滴滴选车型（已有 LLM-First；入口归属仍归 Agent）。

### 非目标（本期）

- 不上多进程「Travel Agent / Food Agent」运行时（逻辑分层即可，进程拆分属更后期）。  
- 不重写滴滴/麦当劳内部 FSM 每一步。  
- 不取消 Tool Schema / Function Calling 约束。  
- 不一次改完所有历史设计文档措辞（以本文 + 架构规范交叉引用为准，旧文标「部分被替代」）。

---

## 3. 目标架构

```text
用户消息
    │
    ▼
Master Agent（现：Dispatcher + MessageRouter + 会话 TaskContext）
    │  裁决：chat | invoke_capabilities | enter_workflow | continue_workflow | exit/switch
    │
    ├─ Capability 调用（探索型，Travel 先行）
    │     travel.weather / travel.ticket / travel.guide / travel.poi / …
    │         → Tool / service
    │
    └─ Workflow（交易型）
          didi.* / mcdonalds.*
              → 既有 Executor 状态机
              → Tool / MCP
```

### 3.1 两类任务

| 类型 | 例子 | 编排方式 |
|------|------|----------|
| **探索型** | 旅游咨询、攻略、天气、组合规划 | Agent 规划 → 调用 0..N 个 Capability → 汇总 |
| **交易型** | 打车、点餐、绑券 | Agent 决定进入后 → Workflow 逐步执行；中途非法意图交回 Agent |

### 3.2 与 LLM-First 的关系

- LLM-First（`llm-first-skill-turn-design.md`）解决的是：**有进行中 Workflow 时，消息归谁**。  
- 本文解决的是：**不该用 Workflow 的场景，根本不要进笼子**。  
- 两者叠加：  
  - Travel 探索 → **默认不进** `SkillExecutor` 步骤表；  
  - 滴滴/麦当劳 → 仍进 Workflow，但每轮入口裁决继续 LLM-First + 硬格式例外。

---

## 4. Travel 改造（一期重点）

### 4.1 现状 → 目标

| 现状 | 目标 |
|------|------|
| `TravelSkill.steps()` 按 capabilities / 默认 all 生成步骤链 | Agent 根据本轮意图选出 capability 列表（可 1 个） |
| `SkillExecutor` 逐步执行 + LLM 中控 CONTINUE | 无「步骤锁」；一次规划一次执行（或短循环） |
| 槽位锁在 SkillContext | `TravelTaskContext`（或通用 TaskContext）挂用户会话 |
| 菜单「1..5」写入 capabilities 后再跑流水线 | 菜单仅作为 **Agent 规划提示**；选「3」= 本轮只要 `ticket` |

### 4.2 Capability 清单（Travel）

建议稳定名称（实现时可先是 Java 服务方法 / Tool 包装，不强制新包名一期到位）：

| Capability | 含义 | 底层 |
|------------|------|------|
| `travel.ticket` | 查余票 | `train_ticket` |
| `travel.weather` | 查天气 | `weather` + city resolver |
| `travel.guide` | 搜攻略 | `web_search` |
| `travel.poi` | 景点 | `amap` search |
| `travel.hotel` | 酒店 | `amap` search |
| `travel.food` | 美食 | `amap` search |
| `travel.route` | 路线 | `amap` route |
| `travel.summarize` | 汇总话术 | LLM |

**禁止**：Capability 内部再实现「问完 A 必须问 B」的全局流程。缺参时：

- 由 **Agent** 决定追问一句，或  
- Capability 返回 `need_slot: origin` 由 Agent 处理。

### 4.3 典型对话（验收）

1. 「周末去杭州玩两天」→ Agent 规划 `guide + poi + weather`（可不含 ticket）。  
2. 「杭州天气怎么样」→ 仅 `weather`。  
3. 「国庆北京5天」→ 菜单选 3 → 仅 `ticket`（可追问出发地）；失败返回真实错误。  
4. Travel 任务未完成时用户说「帮我叫车」→ Agent **enter didi workflow**，Travel 任务挂起或并行（策略见 §6）。

### 4.4 实现落点（一期，不写死类名）

- 弱化 / 旁路：`TravelSkill` 作为「全套流水线」的默认路径。  
- 新增或改造：Travel 意图 → Capability 规划器（可先 LLM JSON：`capabilities[]` + `slots`）→ 执行器（顺序调用 Tools）→ 汇总。  
- 保留菜单 UX，但 **capabilities 必须驱动「调用集合」而非「步骤表默认 all」**（已修 csv 误解析；架构上要去掉对 `SkillExecutor` 步骤链的依赖）。

---

## 5. 滴滴 / 麦当劳（一期只改入口归属）

### 5.1 保留

- 会话状态机、MCP/下单、硬格式绑定、选车/选店等 Workflow 规则。  
- LLM-First Step Cards + 硬格式 CONTINUE。

### 5.2 改变

| 点 | 要求 |
|----|------|
| 进入 Workflow | 仅当 Agent 判定用户要「办事」（打车/点餐），不是领域闲聊 |
| 退出 / 换话题 | Agent 判定 exit/switch；Workflow 不得用「请选择车型」吞掉无关取消/换题 |
| 只读查询 | 「麦当劳有什么优惠」→ Capability/Chat+Tool，不 enter 点餐 Workflow |

一期允许 Executor 内仍有关键词作 **action 实现细节**；入口抢跑禁止扩大。

---

## 6. 会话与状态

### 6.1 TaskContext（Agent 侧）

示例：

```json
{
  "task": "travel_explore",
  "city": "杭州",
  "days": 2,
  "active_capabilities_hint": ["guide", "weather"],
  "updated_at": "..."
}
```

- 探索型任务：**可被新意图覆盖或挂起**，不强制用户「先做完旅游再聊别的」。  
- 交易型 Workflow：仍用现有 `DidiRideSession` / `McDonaldsSession`；与 TaskContext 分离。

### 6.2 并行策略（一期简化）

- 默认：**一个进行中交易 Workflow + 可选一个探索 Task**。  
- 冲突时：Agent 明确挂起/结束其一（沿用挂起栈思想，话术说人话）。

---

## 7. 与现有文档的关系

| 文档 | 关系 |
|------|------|
| `multi-agent-platform-design.md` | 总方向一致；本文细化「Skill≠流程」与 Travel 先行 |
| `llm-first-skill-turn-design.md` | **保留**，专管 Workflow 轮次归属 |
| `travel-skill-v3-modes-design.md` | GUIDE/PLAN/EXPLORE 可映射为 Agent 规划策略；**不再**映射为强制步骤链 |
| `skill-session-ownership-design.md` | 判定权已移交 LLM-First；状态机语义仍参考 |
| `架构规范.md` | 审阅通过后更新「Skill 工作流」章节为 Capability / Workflow 表述 |

---

## 8. 落地分期

| 阶段 | 内容 | 用户可感知 |
|------|------|------------|
| **B0**（本文确认后） | 设计定稿；架构规范交叉引用 | — |
| **B1** | Travel：Capability 规划 + 执行，旁路默认全套 `SkillExecutor` 步骤表 | 选「只查票」真的只查票；插问天气不再盘问人数 |
| **B2** | 滴滴/麦当劳：入口/退出契约测试加固；只读不进 Workflow | 优惠查询不进点餐；取消归属正确 |
| **B3** | 命名清理（Skill→Capability/Workflow）、Domain 壳 | 文档与代码对齐 |
| **B4** | 可选：真正的 Domain Agent 进程/模块 | 平台化 |
| **B5** | Culture Domain（见 `culture-agent-design.md`，一期讲解+识图） | 非遗问答与识图讲解 |

---

## 9. 风险

| 风险 | 缓解 |
|------|------|
| Travel 改动影响现网规划话术 | 特性开关 / 按用户灰度；保留旧路径一周一期 |
| Agent 规划漏调能力 | 菜单数字与自然语言双通道；单测固定「3→仅 ticket」 |
| 与 SkillExecutor 双轨并存复杂 | B1 明确「Travel 新路径优先」；旧路径仅 fallback |
| 过早上多 Agent 进程 | 明确非目标 |

---

## 10. 验收清单

- [ ] Travel：菜单「3」+ 出发地 → 仅车票 Tool；失败话术含真实原因（未开售/接口）  
- [ ] Travel：进行中问天气 → 仅天气，无「出行人数」追问  
- [ ] Travel：完整规划类话术仍可多能力组合，但由 Agent 列出 capabilities，非默认 7 步表  
- [ ] 滴滴/麦当劳：LLM-First + 硬格式仍成立；只读查询不 enter Workflow  
- [ ] `架构规范.md` 更新分层表述；旧 Skill=流水线文档标「部分被替代」

---

## 11. 审阅说明

已确认（2026-08-03）：

1. 方案 **B** 作为下一阶段主线。  
2. Travel Capability 清单按本文 §4.2 执行（实现中可微调）。  
3. 特性开关：`agent.travel.capability-path`（默认 true）。

实现计划见 `docs/design/agent-capability-workflow-plan.md`。
