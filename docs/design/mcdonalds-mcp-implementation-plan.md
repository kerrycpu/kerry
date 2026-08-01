# 麦当劳 MCP 接入 Implementation Plan

> **For agentic workers:** 按 Task 顺序执行；每 Task 完成后跑对应测试。用户明确回复「开始实现」后再动 `src/`。

**Goal:** 接入麦当劳 MCP（外送+到店、领券、积分兑换、活动日历）；只读走 `McDonaldsQueryTool`，点餐/写操作走 `McDonaldsSkillExecutor`；路由可插拔；支持跨 Skill 挂起滴滴。

**Architecture:** 抽取 `SkillRouteContributor`；`McDonaldsApiClient`（Streamable HTTP + 每用户 Bearer Token）；绑定流程（开发期固定 OTP + 粘贴 Token）；Skill 状态机 + 支付二维码 + 「我已支付」查单。

**Tech Stack:** Java 21, Spring Boot 4.x, MCP Streamable HTTP, ZXing, JUnit 5, Mockito, Redis（OTP/Session/Binding）

**Spec:** [`docs/design/mcdonalds-mcp-integration-design.md`](mcdonalds-mcp-integration-design.md)

## Global Constraints

- 不修改 `SkillExecutor.java`、`TravelSkill.java`、`Skill.java`
- 不修改 `DidiSkillExecutor` 业务逻辑（仅抽取 `DidiRouteContributor`）
- 新增/修改 Java 类与方法必须中文 Javadoc（`.cursor/rules/javadoc-standards.mdc`）
- 第三方 MCP 只在 `service/mcdonalds/`；Skill 编排在 `agent/skill/mcdonalds/`
- 写操作（`create-order`、`auto-bind-coupons`、`mall-create-order`、`delivery-create-address`）**不**对 Chat LLM 暴露
- MCP 鉴权：`Authorization: Bearer {user.mcpToken}`；开发 profile 可用 `mcd.mcp.dev-token` fallback
- **不做 McDonaldsMockService**；联调使用真实 Token
- 短信：`local` profile 固定 OTP（默认 `123456`），不发真短信；生产 Provider 后续 Task 预留接口
- Token 绑定 v1：**文字引导 + 用户粘贴**（无 H5）
- 「清空记忆」清除麦当劳 session + binding + OTP
- 未选店问价：**强制 McDonaldsSkill**，不进 QueryTool
- 与滴滴并发：**不清**滴滴会话；`AgentSuspendStack` 挂起恢复

---

## Phase 概览

| Phase | 内容 | 可独立验收 |
|-------|------|------------|
| **P0** | 路由抽取（滴滴/旅游回归） | Router 测试全绿 |
| **P1** | MCP Client + 绑定存储 + 固定 OTP | LiveTest tools/list |
| **P2** | McDonaldsQueryTool（只读） | Tool 单测 + Chat 查日历 |
| **P3** | McDonaldsSkill 绑定 + 点餐主流程 | Skill 单测 |
| **P4** | 领券 / 积分 / 支付二维码 / 挂起栈 | E2E 手工 |
| **P5** | MemoryClear + 文档 | 清空记忆含绑定 |

---

## File Map

| 文件 | 职责 |
|------|------|
| `agent/routing/contributor/SkillRouteContributor.java` | 路由贡献者接口 |
| `agent/routing/contributor/DidiRouteContributor.java` | 从 Router 迁出滴滴快路/分发 |
| `agent/routing/contributor/TravelRouteContributor.java` | 从 Router 迁出旅游 |
| `agent/routing/contributor/McDonaldsRouteContributor.java` | 麦当劳快路/分发/挂起 |
| `agent/routing/AgentSuspendStack.java` | 跨 Skill 挂起栈 |
| `agent/routing/AgentMessageRouter.java` | 瘦身为编排器 |
| `agent/routing/AgentRoute.java` | +MCDONALDS, CONTINUE_MCDONALDS |
| `agent/routing/RouteDecision.java` | +mcdIntent 等 |
| `agent/routing/RouteContext.java` | 聚合 mcd 会话快照 |
| `agent/skill/mcdonalds/McDonaldsSession.java` | 状态 + cart + store |
| `agent/skill/mcdonalds/McDonaldsSessionStore.java` | 会话 TTL |
| `agent/skill/mcdonalds/McDonaldsIntent.java` | 意图/关键词 |
| `agent/skill/mcdonalds/McDonaldsSkillExecutor.java` | 状态机主逻辑 |
| `agent/tool/impl/McDonaldsQueryTool.java` | 只读 Tool |
| `agent/memory/McDonaldsUserBindingStore.java` | phone + mcpToken |
| `agent/memory/McDonaldsBindOtpStore.java` | OTP 暂存 |
| `service/sms/SmsVerificationService.java` | send/verify OTP |
| `service/sms/impl/FixedOtpSmsService.java` | local 固定码 |
| `service/mcdonalds/McDonaldsOutcome.java` | 结果封装 |
| `service/mcdonalds/McDonaldsQueryService.java` | 只读业务 |
| `service/mcdonalds/McDonaldsOrderService.java` | 写操作业务 |
| `service/mcdonalds/PaymentQrService.java` | payH5Url → PNG |
| `service/mcdonalds/impl/McDonaldsApiClient.java` | Streamable HTTP MCP |
| `agent/AgentDispatcher.java` | Contributor 分发 + suspend |
| `agent/handler/impl/MemoryClearHandler.java` | 清 mcd 绑定 |
| `application.properties` | mcd.* / sms.* |
| `pom.xml` | zxing-core, zxing-javase |
| `docs/ARCHITECTURE.md` | 补充麦当劳链路 |

---

### Task 1: 路由基础设施（P0）

**Files:**
- Create: `SkillRouteContributor.java`, `AgentSuspendStack.java`, `SuspendFrame.java`
- Create: `DidiRouteContributor.java`, `TravelRouteContributor.java`
- Modify: `AgentMessageRouter.java`, `AgentDispatcher.java`, `RouteContext.java`
- Test: `AgentMessageRouterTest.java`（迁移/补充，保证滴滴+旅游行为不变）

**Interfaces:**
- `SkillRouteContributor`: enrichContext, tryFastRoute, routingRulesSection, dispatch
- `AgentSuspendStack`: push/pop/peek per userId

- [ ] **Step 1:** 写 `AgentSuspendStackTest`（push CONTINUE_DIDI → pop 得 summary）
- [ ] **Step 2:** 实现 `AgentSuspendStack`、`SuspendFrame`
- [ ] **Step 3:** 将 `AgentMessageRouter` 内滴滴/旅游逻辑迁入 Contributor，Router 只聚合
- [ ] **Step 4:** `AgentDispatcher.dispatchRoutedSkill` 委托 `List<SkillRouteContributor>`
- [ ] **Step 5:** 跑 `AgentMessageRouterTest` + 现有 `DidiSkillExecutorTest` 相关用例 **PASS**

**验收:** 无麦当劳代码时，滴滴/旅游路由行为与重构前一致。

---

### Task 2: 麦当劳路由枚举与 Contributor 骨架（P0）

**Files:**
- Modify: `AgentRoute.java` (+MCDONALDS, CONTINUE_MCDONALDS)
- Modify: `RouteDecision.java` (+McDonaldsIntent 或等价字段)
- Create: `McDonaldsRouteContributor.java`（dispatch 暂 stub false）
- Modify: `RouteContext.java` (+mcdSessionState)
- Test: `McDonaldsRouteContributorTest.java`

- [ ] **Step 1:** 写测试：`WAITING_ORDER_CONFIRM` → `continue_mcdonalds`；「帮我点麦当劳」→ `mcdonalds`
- [ ] **Step 2:** 实现 Contributor 快路与 LLM prompt 段落（Router 聚合 prompt）
- [ ] **Step 3:** `AgentMessageRouterTest` 补充麦当劳用例 **PASS**

---

### Task 3: 绑定存储 + 固定 OTP（P1）

**Files:**
- Create: `McDonaldsUserBindingStore.java`, `McDonaldsBindOtpStore.java`
- Create: `SmsVerificationService.java`, `FixedOtpSmsService.java`
- Modify: `application.properties`

```properties
sms.provider=fixed
sms.fixed.code=123456
sms.otp.ttl=PT5M
sms.otp.cooldown=PT60S
mcd.mcp.url=https://mcp.mcd.cn
mcd.mcp.dev-token=${MCD_MCP_TOKEN:}
mcd.enabled=true
```

- [ ] **Step 1:** `McDonaldsUserBindingStoreTest` — save/get/clear
- [ ] **Step 2:** `FixedOtpSmsServiceTest` — send 后 verify `123456` 成功，错误码失败
- [ ] **Step 3:** 实现 Store + Service（Redis 或内存 Map，与项目 Conversation 一致）
- [ ] **Step 4:** **PASS**

---

### Task 4: McDonaldsApiClient（P1）

**Files:**
- Create: `McDonaldsOutcome.java`, `impl/McDonaldsApiClient.java`
- Test: `McDonaldsApiClientLiveTest.java`（`@EnabledIfEnvironmentVariable` 或 local profile）

**Interfaces:**
- `initialize()` / `listTools()` / `callTool(userId, toolName, arguments)`
- Header: `Authorization: Bearer {binding.mcpToken}` 或 dev-token fallback

- [ ] **Step 1:** 实现 MCP Streamable HTTP 握手（参考官方 README + `DidiApiClient` 结构）
- [ ] **Step 2:** LiveTest：`tools/list` 非空；`campaign-calendar` 可调
- [ ] **Step 3:** 429 时记录 warn 并返回 Outcome 错误

**验收:** local + 有效 dev-token 时 LiveTest 绿。

---

### Task 5: McDonaldsQueryService + QueryTool（P2）

**Files:**
- Create: `McDonaldsQueryService.java`, `McDonaldsQueryTool.java`
- Test: `McDonaldsQueryToolTest.java`

- [ ] **Step 1:** 测试 — 未绑定 user 返回「请先绑定」；`campaign_calendar` action 调 service
- [ ] **Step 2:** 测试 — `create_order` action 被拒绝
- [ ] **Step 3:** 实现只读 action 映射（§9.2 design doc）
- [ ] **Step 4:** 门禁：execute 前 `bindingStore.require(userId)`
- [ ] **Step 5:** **PASS**

**验收:** Chat 可问「麦当劳活动日历」（已绑定用户）。

---

### Task 6: McDonaldsSession + SkillExecutor 绑定流（P3）

**Files:**
- Create: `McDonaldsSession.java`, `McDonaldsSessionStore.java`, `McDonaldsIntent.java`
- Create: `McDonaldsSkillExecutor.java`（先只做 BIND + 门禁）
- Test: `McDonaldsSkillExecutorTest.java`

**状态（绑定）:** WAITING_BIND_PHONE → WAITING_BIND_OTP → WAITING_BIND_TOKEN → 完成

- [ ] **Step 1:** 测试 — 未绑定说「点麦当劳」→ 索要手机号
- [ ] **Step 2:** 测试 — 手机号 → OTP 提示 → `123456` → 索要 Token
- [ ] **Step 3:** 测试 — 粘贴 Token → `query-my-account` 冒烟 → binding 写入
- [ ] **Step 4:** 实现；Token 粘贴识别（长度/前缀启发 + trim）
- [ ] **Step 5:** **PASS**

---

### Task 7: 点餐状态机 — 选店 + Top3 + 改单 + 算价确认（P3）

**Files:**
- Extend: `McDonaldsSkillExecutor.java`, `McDonaldsOrderService.java`

- [ ] **Step 1:** 测试 — 外送/到店分支；`WAITING_STORE` 选店后进 `WAITING_ITEMS`
- [ ] **Step 2:** 测试 — 商品 Top3 展示；用户选「2」
- [ ] **Step 3:** 测试 — 「换成巨无霸」回 WAITING_ITEMS 且 cart 更新
- [ ] **Step 4:** 测试 — calculate-price → WAITING_ORDER_CONFIRM 展示明细
- [ ] **Step 5:** 测试 — 「麦辣鸡腿堡多少钱」路由进 Skill（McDonaldsRouteContributor）
- [ ] **Step 6:** 实现 + **PASS**

---

### Task 8: 下单 + 支付二维码 + 我已支付（P4）

**Files:**
- Create: `PaymentQrService.java`（ZXing）
- Extend: `McDonaldsSkillExecutor` — WAITING_PAYMENT

- [ ] **Step 1:** `PaymentQrServiceTest` — URL → PNG bytes 非空
- [ ] **Step 2:** `pom.xml` 添加 zxing 依赖
- [ ] **Step 3:** 测试 — 确认下单 → mock create-order 返回 payH5Url → verify sendImage
- [ ] **Step 4:** 测试 — 「我已支付」→ query-order 状态分支
- [ ] **Step 5:** **PASS**

---

### Task 9: 领券 + 积分兑换子流程（P4）

**Files:**
- Extend: `McDonaldsSkillExecutor.java`

- [ ] **Step 1:** BIND_COUPONS — 确认 → auto-bind-coupons → 展示
- [ ] **Step 2:** POINTS_REDEEM — 列表 Top3 → 详情 → 确认 → mall-create-order
- [ ] **Step 3:** 单测覆盖 **PASS**

---

### Task 10: 外送新建地址 + AgentSuspendStack 集成（P4）

**Files:**
- Extend: `McDonaldsSkillExecutor`, `McDonaldsRouteContributor`

- [ ] **Step 1:** 对话收集 city/contact/phone/address/detail → delivery-create-address
- [ ] **Step 2:** 测试 — 滴滴 WAITING_CAR_TYPE 时说「先点麦当劳」→ push suspend → 麦当劳 DONE → pop 提示继续打车
- [ ] **Step 3:** 确认 **未** 调用 `clearDidiSession`
- [ ] **Step 4:** **PASS**

---

### Task 11: MemoryClear + 文档（P5）

**Files:**
- Modify: `MemoryClearHandler.java`
- Modify: `docs/ARCHITECTURE.md`, `docs/架构规范.md`（Tool 清单 + 路由）

- [ ] **Step 1:** MemoryClear 清除 binding + otp + mcd session
- [ ] **Step 2:** 回复文案增加麦当劳绑定行
- [ ] **Step 3:** 更新架构文档

---

### Task 12: 手工 E2E 清单

- [ ] 绑定：手机号 → 123456 → 粘贴 Token → query-my-account 成功
- [ ] 只读：活动日历、附近门店（QueryTool）
- [ ] 到店：选店 → 麦辣鸡腿堡套餐 Top3 → 改单 → 算价 → 确认 → 二维码 → 我已支付
- [ ] 外送：新建地址 → 选店 → 下单
- [ ] 领券：一键领券
- [ ] 积分：兑换券
- [ ] 中断：滴滴选车中插入麦当劳 → 完成后恢复滴滴
- [ ] 清空记忆：绑定被清除

---

## 风险与 Task 依赖

```
Task 1 → Task 2
Task 3 → Task 4 → Task 5
Task 3,4 → Task 6 → Task 7 → Task 8
Task 7 → Task 9, Task 10
Task 1 → Task 10
All → Task 11 → Task 12
```

| 风险 | 缓解 |
|------|------|
| Streamable HTTP 实现复杂 | Task 4 独立 LiveTest；参考官方 mcp-mcp-server 示例 |
| 用户粘贴 Token 格式乱 | trim + 最小长度校验；失败提示重新复制 |
| ZXing 微信扫码 | 同时发文字 payH5Url |
| 路由重构回归 | Task 1 完成前跑全量 Router/Didi 测试 |

---

## v2  backlog（本 plan 不做）

- 真实短信 Provider（阿里云/腾讯云）
- H5 Token 绑定页
- 团餐 / 得来速 / 预约 / 积分实物
- 生产环境 per-user Token 批量管理后台

---

## 开始编码前检查

- [ ] 用户回复「**开始实现**」
- [ ] `MCD_MCP_TOKEN` 已配置于 local 环境（dev-token 联调）
- [ ] Redis 可用（与现有短期记忆一致）
