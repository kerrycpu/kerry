# LLM-First Skill 轮次裁决设计

> 状态：**待用户审阅规格**（2026-08-03）  
> 决策：方案 **B** — 默认每轮 LLM 先裁决；仅硬格式输入保留规则快路  
> 关联：`skill-session-ownership-design.md`（本设计将翻转其「规则优先」契约）、`AgentMessageRouter`、各 Skill Executor  
> 动机截图反例：麦当劳点餐中用户说「取消」→ 被挂起的滴滴会话规则续聊成「请选择车型」

## 1. 问题

当前 SSO 实现是 **规则续聊表优先**（`tryContinueFastRoute` → 关键词 / 关闭表 / Order 抢跑），LLM 仅在未命中时介入。

后果：

- 多 Skill 同时 active 时，规则按 Contributor 顺序吞消息  
- 「取消」「外送」「确认」等短句被绑到错误流程  
- Skill 内状态机「固定下一步」，用户话与期望不一致仍硬推  

用户要求：

> 所有消息统一先让 LLM 看；进入 Skill 后也由 LLM 判断是否匹配「下一步描述」；只有匹配才走规定动作，否则由 LLM 决定下一步操作。

## 2. 目标与非目标

### 目标

1. **判定权在 LLM**：归属（continue / exit / switch / new / chat）与是否匹配当前步骤，默认由 LLM 输出。  
2. **执行仍确定性**：`step_match` 只触发 Skill 已注册的 `action`，不由 LLM 自由写代码路径。  
3. **Skill 自描述**：每个进行中状态提供 Step Card（waiting_for / accept / reject / on_match_action）。  
4. **硬格式例外（方案 B）**：仅手机号、OTP、Token 等格式极硬的输入可规则 CONTINUE。  
5. **反例必过**：点餐中说「取消」不得进入滴滴选车型。

### 非目标（本期）

- 取消 Skill 状态机本身（状态仍要存）  
- 用 LLM 生成任意 Tool 参数而不经 Schema（仍走现有 Tool/MCP）  
- 一次改完所有 Executor 内部每一处关键词（二期收干净）  
- 为降延迟做本地小模型（可后续）

## 3. 契约翻转（相对 SSO）

| 转移 | 旧决策者 | 新决策者 |
|------|----------|----------|
| CONTINUE / step_match | 规则表优先 | **LLM**（硬格式例外） |
| EXIT / SWITCH / NEW / CHAT | 规则 + LLM | **LLM**（硬格式例外） |
| 硬格式绑定输入 | 规则 | **规则保留** |

`tryContinueFastRoute`：**删除或仅保留 `isHardFormatContinue`**，不得再承担「取消/确认/外送/地名」等语义续聊。

关闭续聊表（`didi-closed-continue-table-design.md`）降级为 **Step Card 文案素材**，不再作为路由快路。

## 4. 总闸流程

```text
用户消息 text
  │
  ├─ 收集 RouteContext（各 Skill state + 槽位摘要）
  │
  ├─ 若存在 hard-format 等待态且 text 通过格式校验
  │     → decision = step_match(对应 skill/action)   【唯一规则快路】
  │
  └─ 否则
        → 组装 Prompt：全局规则 + 全部 active Step Cards + 用户原文
        → LLM → TurnDecision JSON
        → sanitize → dispatch
```

多 Skill active 时：**所有** Step Card 一并给出，由 LLM 选择 `target_skill`，禁止按 `@Order` 抢跑。

## 5. Step Card（Skill 自描述）

由各 `SkillRouteContributor`（或 Executor）实现，例如：

```text
skill: didi
state: WAITING_CAR_TYPE
waiting_for: 用户选择车型，或取消本次叫车 / 改点
accept_examples: 快车；特惠快车；专车；不要了；取消叫车；下车改成城站
reject_examples: 取消（未说明取消什么，且同时有其它进行中流程时）；点个汉堡；今天天气
on_match_actions:
  - select_car   # 解析到具体车型名
  - abort        # 放弃本次叫车
  - correct_route
```

```text
skill: mcdonalds
state: WAITING_ITEMS
waiting_for: 加购餐品、说「就这些」结算、或取消本次点餐
accept_examples: 再来份薯条；就这些；不点了；取消点餐
reject_examples: 快车；确认上下车点
on_match_actions: add_item | checkout | abort
```

硬格式卡示例：

```text
skill: mcdonalds
state: WAITING_BIND_OTP
waiting_for: 4–6 位数字验证码
hard_format: otp_4_to_6
on_match_action: submit_otp
```

## 6. TurnDecision（统一 JSON）

```json
{
  "decision": "step_match | exit | switch | new | chat",
  "target_skill": "didi | mcdonalds | travel | null",
  "action": "select_car | abort | confirm_location | add_item | checkout | submit_otp | null",
  "slots": { "car_type": "", "origin": "", "destination": "", "item_query": "" },
  "clear_didi": false,
  "clear_mcd": false,
  "clear_travel": false,
  "user_reply": ""
}
```

### 语义

| decision | 含义 |
|----------|------|
| `step_match` | 用户在回答 `target_skill` 当前步；执行 `action`（可带 slots） |
| `exit` | 结束 `target_skill`（或全部 active，由 LLM 指定）；可设 clear_* |
| `switch` | 进入另一 Skill；可挂起当前（clear_当前=false） |
| `new` | 同 Skill 静默重开（clear_自身=true） |
| `chat` | 交 ChatHandler；通常 clear 无关 pending 由 LLM 标明 |

`user_reply`：当需要系统先说一句再执行、或仅提示时使用（例如「已取消点餐」）；为空则只靠 action 副作用发消息。

### Sanitize

- `step_match` 不得 clear 自身会话  
- `action` 必须属于该 state 声明的 `on_match_actions`，否则降级 `chat` 或再问一句  
- `continue_*` 旧路由枚举可映射为 `step_match` 以兼容 dispatch

## 7. 硬格式白名单（方案 B 唯一规则快路）

| Skill | State | 校验 |
|-------|-------|------|
| mcdonalds | WAITING_BIND_PHONE | 11 位手机号 |
| mcdonalds | WAITING_BIND_OTP | 4–6 位数字 |
| mcdonalds | WAITING_BIND_TOKEN | Token 形态 |

其它一律 LLM。若日后增加同类硬格式，必须改本表并写测试，禁止悄悄加语义关键词快路。

## 8. Executor 改造原则

1. 入口优先消费路由下发的 `action` + `slots`。  
2. 禁止在 `handleActiveSession` 开头用「取消/确认/外送」等规则抢分支（硬格式除外）。  
3. 状态迁移只发生在 `action` 执行成功之后。  
4. 一期允许内部仍有规则作 **action 实现细节**（如从 slots 取车型）；二期再收。

## 9. 落地分期

### 一期（治瞎跳，必做）

1. 新 `TurnDecision` + Prompt 组装（Step Cards）。  
2. `AgentMessageRouter.route`：硬格式 → 否则 LLM-first；掏空语义 `tryContinueFastRoute`。  
3. 滴滴 / 麦当劳 / Travel 提供 Step Card。  
4. 验收用例：  
   - 麦当劳 WAITING_ITEMS + 滴滴 WAITING_CAR_TYPE +「取消」≠ 选车型提示  
   - 「快车」在仅滴滴选车态 → `select_car`  
   - OTP 合法数字 → 规则快路不经 LLM（可 mock 验证未调 LLM）

### 二期

- Executor 内残留关键词路径清理  
- Step Card 从代码常量化为可配置  
- 延迟优化（缓存、短答专用小 prompt）

## 10. 风险与缓解

| 风险 | 缓解 |
|------|------|
| 每轮多 1 次路由 LLM | 接受；硬格式不调；后续可短 prompt |
| LLM 误判 step_match | reject_examples + action 白名单校验 |
| 「确认」「快车」变慢 | 产品接受；可对高置信短答做二期优化 |
| 与旧 SSO 文档冲突 | 本文生效后更新 `skill-session-ownership-design.md` 状态为「判定权已移交 LLM-First」 |

## 11. 验收清单

- [x] 无 hard-format 时，`tryContinueFastRoute` 语义路径不再单独决定 CONTINUE  
- [x] 双 Skill +「取消」不出现「请选择车型」（路由层：mock LLM → continue_mcd；禁止规则 CONTINUE_DIDI）  
- [x] 单滴滴选车态 +「快车」仍能下单/确认流（经 LLM continue_didi）  
- [x] 绑定 OTP 仍可规则通过且可不调用路由 LLM  
- [x] SSO 文档已标注判定权移交 LLM-First；架构规范交叉引用可随主规范例行更新

## 12. 审阅说明

请确认本规格后，再进入 `writing-plans` 与实现。若需调整：硬格式范围、JSON 字段名、或一期是否包含 Travel，请直接批注。
