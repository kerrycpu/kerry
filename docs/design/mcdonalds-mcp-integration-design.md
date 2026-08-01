# 麦当劳 MCP 接入设计

> **状态**：方案已确认（2026-07-31），待 implementation plan 后编码  
> **关联**：[麦当劳 MCP 官方仓库](https://github.com/M-China/mcd-mcp-server)、[开放平台](https://open.mcd.cn/mcp/)、本项目滴滴 Skill（`didi-ride-skill-design.md`）

---

## 1. 背景与目标

### 1.1 背景

项目已具备 Agent 调度、Tool 框架、MCP HTTP 客户端实践（滴滴 `DidiApiClient`）。麦当劳中国提供远程 MCP Server（`https://mcp.mcd.cn`，Streamable HTTP + Bearer Token），覆盖外送、到店、领券、积分兑换、活动日历等能力。

### 1.2 目标

用户可通过自然语言完成：

| 类别 | 能力 |
|------|------|
| **只读（Chat + Tool）** | 附近门店、菜单/详情、营养、活动日历、可领券列表、我的券/积分、积分商品列表与详情、订单查询 |
| **写操作（Skill 编排）** | 外送/到店点餐、对话新建地址、算价、改单、确认下单、支付二维码、「我已支付」查单、一键领券、积分兑换下单 |

### 1.3 已确认产品决策（2026-07-30）

| 项 | 决策 |
|----|------|
| 就餐场景 | **外送 + 到店取餐**（v1）；团餐/得来速/预约列为 v2 |
| 领券 / 积分 / 日历 | **包含**；领券与积分兑换走 Skill 确认流 |
| 只读查询 | **走 Tool**，不走 Skill |
| 用户身份 | **每个微信用户绑定自己的手机号** |
| 支付 | **二维码图片** + 文字说明；用户回复 **「我已支付」** 后查单 |
| 地址 | **支持对话中新建**（`delivery-create-address`） |
| 商品歧义 | 展示 **Top 3** 候选 |
| 改单 | **允许**（确认下单前可换品/改数量） |
| 与滴滴并发 | **不清滴滴会话**；先完成麦当劳，结束后 **回到原 Skill 断点** |
| Token | **已获取**（开发联调）；生产按 **每用户 Bearer Token** 调用 MCP，**不做 Mock** |
| 路由 | **抽取可插拔路由贡献者**，避免 `AgentMessageRouter` 无限膨胀 |

### 1.4 补充确认（2026-07-31）

| 项 | 决策 |
|----|------|
| 手机号绑定 | **需要短信验证码**（非自述即绑） |
| 清空记忆 | **一并清除**麦当劳手机号 + MCP Token 绑定 |
| 未选店问价 | **强制进 Skill 选店**（不走 QueryTool 裸查价） |
| MCP 用户身份 | 接入文档 §2.2：**`Authorization: Bearer {MCP_TOKEN}`** 识别用户身份与权限；每用户绑定后使用 **该用户自己的 Token** |

---

## 2. 非目标（v1）

- 团餐（beType=6）、得来速（beType=5）、预约单（`reservationDate`）
- 积分兑换**实物**下单（`mall-create-order-physical`）— v2
- 修改通用 `SkillExecutor` / `TravelSkill` / `Skill.java`

---

## 3. 架构总览

```
用户消息
    │
    ▼
AgentDispatcher
    │
    ▼
AgentMessageRouter（编排器，薄）
    ├─ SkillRouteContributor × N（滴滴 / 旅游 / 麦当劳…）
    ├─ AgentSuspendStack（跨 Skill 挂起与恢复）
    └─ LLM 统一路由 prompt（由各 Contributor 拼装上下文与规则）
    │
    ├─► McDonaldsSkillExecutor（点餐 / 领券 / 积分兑换 / 写地址）
    │       └─ McDonaldsOrderService → McDonaldsApiClient → MCP
    │
    ├─► DidiSkillExecutor / SkillExecutor（不变；可被挂起）
    │
    └─► ChatHandler
            └─ McDonaldsQueryTool（只读）→ McDonaldsQueryService → McDonaldsApiClient
```

### 3.1 三层职责

| 层 | 包路径 | 职责 |
|----|--------|------|
| **Skill** | `agent/skill/mcdonalds/` | 多轮状态机、槽位、Top3 选品、改单、算价确认、下单、支付等待、「我已支付」、领券/积分兑换确认 |
| **Tool** | `agent/tool/impl/McDonaldsQueryTool` | **仅只读** MCP 能力；对 Chat LLM **可见**（`supports=true`） |
| **Service** | `service/mcdonalds/` | Streamable HTTP MCP 客户端、Tool 发现/调用、响应解析、限流；**按 userId 取绑定 Token 写入 Authorization 头** |
| **Service** | `service/sms/`（新建） | 发送/校验绑定用手机短信验证码 |

写操作（`create-order`、`auto-bind-coupons`、`mall-create-order`、`delivery-create-address`）**不**暴露给 Chat LLM，仅 Skill 或 Service 内部调用。

---

## 4. MCP 接入

### 4.1 连接参数

```properties
mcd.mcp.url=https://mcp.mcd.cn
mcd.mcp.dev-token=${MCD_MCP_TOKEN}   # 仅开发/联调；生产请求用 per-user Token
mcd.enabled=true
mcd.http.connect-timeout=PT5S
mcd.http.read-timeout=PT30S
mcd.bind.otp-length=6
mcd.bind.otp-ttl=PT5M
mcd.bind.otp-cooldown=PT60S
```

- 协议：**Streamable HTTP**（MCP ≤ 2025-06-18）
- 鉴权（官方 §2.2）：请求头 **`Authorization: Bearer {MCP_TOKEN}`**，用于 **识别用户身份与权限**
- **运行时**：`McDonaldsApiClient` 从 `McDonaldsUserBindingStore` 取该微信用户的 `mcpToken`；未绑定则拒绝调用并引导绑定
- **开发联调**：可配置 `mcd.mcp.dev-token` 作为 fallback（仅 local profile）
- 限流：600 req/min/Token；Client 层按 **Token** 维度令牌桶

### 4.2 MCP Tool 映射

| MCP Tool | 暴露方式 | 内部 action |
|----------|----------|-------------|
| `query-nearby-stores` | QueryTool | `nearby_stores` |
| `delivery-query-addresses` | QueryTool / Skill | `list_addresses` |
| `delivery-create-address` | **Skill only** | `create_address` |
| `delivery-query-stores` | Skill | `delivery_stores` |
| `query-meals` | QueryTool | `meals` |
| `query-meal-detail` | QueryTool | `meal_detail` |
| `list-nutrition-foods` | QueryTool | `nutrition` |
| `calculate-price` | Skill | `calculate_price` |
| `create-order` | Skill | `create_order` |
| `query-order` | QueryTool + Skill | `query_order` |
| `campaign-calendar` | QueryTool | `campaign_calendar` |
| `available-coupons` | QueryTool | `available_coupons` |
| `auto-bind-coupons` | Skill | `bind_coupons` |
| `query-my-coupons` | QueryTool | `my_coupons` |
| `query-my-account` | QueryTool | `my_points` |
| `mall-points-products` | QueryTool | `points_products` |
| `mall-product-detail` | QueryTool | `points_product_detail` |
| `mall-create-order` | Skill | `points_redeem` |
| `query-store-coupons` | QueryTool / Skill | `store_coupons` |

### 4.3 McDonaldsApiClient

参考 `DidiApiClient` 实现，差异点：

- Streamable HTTP 会话管理（initialize / tools/list / tools/call）
- 每次 `tools/call` 请求头携带 **`Authorization: Bearer {user.mcpToken}`**（见 §5）
- 429 退避重试；错误码统一转为 `McDonaldsOutcome`

---

## 5. 用户绑定（短信 + MCP Token）

### 5.1 身份模型（已确认）

麦当劳 MCP 接入文档 **§2.2 传输协议与安全** 规定：

- 使用 **Streamable HTTP**
- 请求头 **`Authorization: Bearer YOUR_MCP_TOKEN`** 用于 **识别用户身份和权限**

因此本项目中：

- 每个微信用户须绑定 **手机号（短信验证）** + **该手机号在 [open.mcd.cn](https://open.mcd.cn/mcp/) 登录后申请的 MCP Token**
- 所有 MCP 调用使用 **该用户自己的 Token**，而非 Bot 共用 Token（开发环境除外）

### 5.2 本地存储

```java
// agent/memory/McDonaldsUserBindingStore.java
record McDonaldsUserBinding(String phone, String mcpToken, Instant boundAt) {}
// userId → McDonaldsUserBinding，长期持久化（Redis 或 PG）
```

```java
// agent/memory/McDonaldsBindOtpStore.java（Redis，短 TTL）
// phone → { code, userId, expiresAt, lastSentAt }
```

### 5.3 绑定状态机（Skill 前置或独立 BIND 子流程）

```
[未绑定] 任意麦当劳意图
  → WAITING_BIND_PHONE：请发送 11 位手机号

WAITING_BIND_PHONE
  → 校验格式 → SmsVerificationService.sendOtp(phone)
  → WAITING_BIND_OTP：「验证码已发送，请回复 6 位数字」

WAITING_BIND_OTP
  → 校验 OTP（错误 ≤3 次锁定 10 分钟）
  → WAITING_BIND_TOKEN：引导获取 MCP Token

WAITING_BIND_TOKEN
  → 文案示例：
    「请使用手机号 {phone} 登录 https://open.mcd.cn/mcp/
     申请 MCP Token，并将 Token 粘贴发送给我（勿发给他人）」
  → 用户粘贴 Token → 写入 BindingStore
  → 调 query-my-account 冒烟 → 绑定成功 → 继续原意图

已绑定用户换绑：说「更换麦当劳账号」→ 重新走 BIND 流程
```

### 5.4 短信验证码

新建 `service/sms/`（Provider 在 implementation plan 中选型，如阿里云/腾讯云）：

| 能力 | 说明 |
|------|------|
| `sendOtp(phone, userId)` | 生成 6 位码，Redis 存 5 分钟，同号 60s 冷却 |
| `verifyOtp(phone, code)` | 一次性消费；失败计数 |

**门禁**：未绑定用户调用 `McDonaldsQueryTool` 或进入 `McDonaldsSkill` 时，优先进入 BIND 流程。

### 5.5 ApiClient 取 Token

```java
McDonaldsUserBinding binding = bindingStore.require(userId);
// HTTP Header: Authorization: Bearer {binding.mcpToken()}
```

`McDonaldsQueryTool` / `McDonaldsSkillExecutor` 均传入 `userId`，Client 内部解析 Token。

---

## 6. 路由重构（抽取路由）

### 6.1 动机

`AgentMessageRouter` 已含滴滴 + 旅游；再加麦当劳会继续膨胀。按已确认决策 **抽取可插拔路由**。

### 6.2 新结构

```
agent/routing/
├── AgentMessageRouter.java       # 编排：聚合 Context → 规则快路 → LLM → RouteDecision
├── AgentRoute.java               # + MCDONALDS, CONTINUE_MCDONALDS
├── RouteDecision.java            # + mcdIntent 等扩展字段（或泛型 payload）
├── RouteContext.java             # 聚合各 Skill 快照
├── AgentSuspendStack.java        # userId → Deque<SuspendFrame>
├── SuspendFrame.java             # route + 简要状态描述
└── contributor/
    ├── SkillRouteContributor.java
    ├── DidiRouteContributor.java
    ├── TravelRouteContributor.java
    └── McDonaldsRouteContributor.java
```

### 6.3 SkillRouteContributor 接口

```java
public interface SkillRouteContributor {
    /** 贡献 RouteContext 片段（会话状态、pending 描述） */
    void enrichContext(String userId, RouteContext.Builder builder);

    /** 规则快路（进行中会话、关键词），优先于 LLM */
    Optional<RouteDecision> tryFastRoute(String userMessage, RouteContext ctx);

    /** 贡献 LLM 路由 prompt 段落 */
    String routingRulesSection();

    /** AgentDispatcher 分发执行 */
    boolean dispatch(String userId, String text, ILinkClient client, RouteDecision decision);
}
```

`AgentMessageRouter` 注入 `List<SkillRouteContributor>`，按 `@Order` 执行快路与分发。

### 6.4 麦当劳路由规则（摘要）

| 条件 | 路由 |
|------|------|
| 麦当劳会话非 IDLE | `CONTINUE_MCDONALDS` |
| 关键词：麦当劳/麦乐送/金拱门/麦辣/领券/麦麦省 + 点餐意图 | `MCDONALDS` |
| 只读：「附近麦当劳」「活动日历」且无进行中点餐 | `CHAT`（QueryTool；**须已绑定**） |
| 「麦辣鸡腿堡多少钱」等 **问价/点餐** 且无进行中会话 | `MCDONALDS`（**强制 Skill 选店**） |
| 滴滴 `WAITING_CAR_TYPE` 且用户说「先点个麦当劳」 | `MCDONALDS` + **挂起滴滴**（见 §7） |

---

## 7. 跨 Skill 挂起与恢复

### 7.1 需求

用户正在滴滴选车型时说「先帮我点个麦当劳」：

- **不清** `DidiRideSession` / `PendingDidiRide`
- 先走麦当劳完整流程
- 麦当劳 `DONE` 后提示可继续打车

### 7.2 AgentSuspendStack

```java
record SuspendFrame(AgentRoute route, String summary) {}
// 例：SuspendFrame(CONTINUE_DIDI, "估价已完成，等待选择快车/专车")
```

**进入麦当劳前**（`McDonaldsRouteContributor`）：

1. 若 `didiSession.state != IDLE` → `suspendStack.push(userId, CONTINUE_DIDI, summary)`
2. **不** 设置 `clearDidiSession=true`

**麦当劳结束后**（`McDonaldsSkillExecutor.finishSession`）：

1. `session → DONE`，清 `McDonaldsSession`
2. `pop = suspendStack.pop(userId)`
3. 若 `pop.route == CONTINUE_DIDI` → 回复：「麦当劳流程已结束。您之前的打车还在：{summary}，直接回复车型或「确认」继续。」

**下一消息路由**：滴滴 `tryFastRoute` 仍识别 `WAITING_*` → `continue_didi`。

### 7.3 与旅游 Skill

同理可挂起 `CONTINUE_TRAVEL`；麦当劳优先时不 `clear_travel_pending`。

---

## 8. McDonaldsSkillExecutor

### 8.1 子流程

| 子流程 | 触发示例 | 说明 |
|--------|----------|------|
| **ORDER** | 「麦辣鸡腿堡套餐」 | 外送/到店点餐主流程 |
| **BIND_COUPONS** | 「帮我领麦当劳券」 | `auto-bind-coupons`，结果确认 |
| **POINTS_REDEEM** | 「用积分换香骨鸡」 | 列表 → 详情 → 确认 → `mall-create-order` |
| **CREATE_ADDRESS** | 外送流程内或独立 | 对话收集 city/contact/phone/address/detail |

只读查询 **不进入** SkillExecutor，由 ChatHandler + `McDonaldsQueryTool` 处理。

### 8.2 点餐状态机（ORDER）

```
IDLE
  → [未绑定] → §5.3 BIND 流程 → 成功后回到 ORDER
  → [已绑] → WAITING_SCENE（外送 / 到店）

WAITING_SCENE
  → 外送 → WAITING_ADDRESS（列表 / 新建）
  → 到店 → WAITING_STORE（nearby + 选择）

WAITING_ADDRESS / WAITING_STORE
  → 选定 → WAITING_ITEMS（解析商品名）

WAITING_ITEMS
  → 匹配 Top3 → 用户选 1/2/3 或口述
  → 可选 query-meal-detail → WAITING_ITEMS（改规格）
  → 用户「加一份薯条」→ 修改 cart → 仍 WAITING_ITEMS

WAITING_ITEMS + 用户「就这些」
  → calculate-price → WAITING_ORDER_CONFIRM

WAITING_ORDER_CONFIRM
  → 「确认下单」→ create-order → WAITING_PAYMENT
  → 「换成巨无霸」→ 回 WAITING_ITEMS
  → 「取消」→ DONE

WAITING_PAYMENT
  → 发 payH5Url 二维码 + 链接
  → 「我已支付」→ query-order
      → 已支付 → DONE + 订单摘要
      → 仍待支付 → 提醒扫码 / 再查
```

### 8.3 Top 3 选品

1. `query-meals` 拉当前门店菜单  
2. 本地模糊匹配 + 可选轻量 LLM 排序  
3. 展示：

```
找到多个「麦辣鸡腿堡」相关商品，请回复序号：
1. 麦辣鸡腿堡套餐 — ¥xx
2. 麦辣鸡腿堡 — ¥xx
3. 麦辣鸡腿堡大套餐 — ¥xx
也可直接说「要 2」或「换成巨无霸套餐」
```

### 8.4 改单规则

- **允许**：`WAITING_ITEMS`、`WAITING_ORDER_CONFIRM` 阶段  
- **操作**：换商品、改 quantity、加购、移除、换券（`couponId`）  
- **每次变更**后重新 `calculate-price` 再展示明细  
- **禁止**：`WAITING_PAYMENT` 之后改单（提示重新下单或联系门店）

### 8.5 支付与二维码

1. `create-order` 返回 `payH5Url`  
2. `PaymentQrService`（`service/mcdonalds/` 或 `service/reply/`）用 **ZXing** 生成 PNG  
3. `ILinkClient.sendImage(userId, png, "mcd-pay.png", "")` + 文字订单摘要  
4. 会话进入 `WAITING_PAYMENT`，保存 `orderId`  

依赖：`com.google.zxing:core` + `javase`（新增 Maven 依赖）。

### 8.6 「我已支付」

- 关键词：`我已支付` / `付好了` / `支付完成`  
- 仅 `WAITING_PAYMENT` 有效  
- 调 `query-order`：`orderStatus` 非「待支付」→ 成功话术；否则提示继续扫码  

### 8.7 领券流程（BIND_COUPONS）

```
IDLE → 确认「将为您领取当前可领麦麦省优惠券」→ 用户确认
  → auto-bind-coupons → 展示结果 → DONE
```

### 8.8 积分兑换（POINTS_REDEEM）

```
IDLE → mall-points-products（或用户指定商品名）
  → Top3 / 详情 mall-product-detail
  → 确认积分扣减 → mall-create-order
  → 展示券码 / 订单号 → DONE
```

---

## 9. McDonaldsQueryTool（只读）

### 9.1 注册

- `name()`：`mcdonalds_query`  
- `supports()`：**true**（Chat LLM 可见）  
- `execute()`：**拒绝**任何写 action；若 LLM 传 `create_order` 等，返回「请直接说『帮我点麦当劳』走点餐流程」

### 9.2 action 列表

| action | 说明 |
|--------|------|
| `nearby_stores` | 附近门店（需 location/address） |
| `meals` | 菜单（需 storeCode） |
| `meal_detail` | 餐品详情 |
| `nutrition` | 营养列表 |
| `campaign_calendar` | 活动日历 |
| `available_coupons` | 可领券列表 |
| `my_coupons` | 我的券 |
| `my_points` | 积分账户 |
| `points_products` | 积分兑换列表 |
| `points_product_detail` | 积分商品详情 |
| `query_order` | 查单（需 orderId） |
| `store_coupons` | 门店可用券 |

### 9.3 与 Skill 边界

| 用户说法 | 路径 |
|----------|------|
| 「附近有什么麦当劳」 | Chat → `mcdonalds_query`（须已绑定） |
| 「麦辣鸡腿堡多少钱」且 **无进行中点餐** | Router → **McDonaldsSkill**（先选店再报价） |
| 「帮我点一个麦辣鸡腿堡」 | Router → **McDonaldsSkill** |
| 「帮我领麦当劳的券」 | Router → **McDonaldsSkill**（BIND_COUPONS） |

进行中麦当劳会话时，只读 query 可由 Skill 内快捷处理或仍走 Chat（Router 优先 `CONTINUE_MCDONALDS`）。

---

## 10. 会话与暂存

| 类 | 职责 |
|----|------|
| `McDonaldsSession` | 状态、beType、storeCode、addressId、cart items、算价快照、orderId |
| `McDonaldsSessionStore` | Redis/内存，TTL=`agent.memory.ttl` |
| `McDonaldsUserBindingStore` | userId → phone + mcpToken |
| `McDonaldsBindOtpStore` | 绑定 OTP 暂存 |
| `AgentSuspendStack` | 挂起的滴滴/旅游断点 |

**「清空记忆」**（`MemoryClearHandler`）须 **一并清除**：

- `McDonaldsSessionStore`（点餐会话）
- `McDonaldsUserBindingStore`（手机号 + MCP Token）
- `McDonaldsBindOtpStore`（进行中 OTP）
- 回复文案增加「麦当劳账号绑定」一行

---

## 11. AgentDispatcher 变更

1. 注入 `List<SkillRouteContributor>` 替代直接依赖多个 Executor（或 Contributor 内部持有 Executor）  
2. `applyClearFlags`：麦当劳路由 **默认** `clearDidiSession=false`、`clearTravelPending=false`  
3. `dispatchRoutedSkill` 委托各 Contributor.dispatch  
4. 新增 trace mark：`mcd-skill` / `mcd-query-tool`

---

## 12. 包与文件清单（计划新增）

```
agent/routing/contributor/
  SkillRouteContributor.java
  DidiRouteContributor.java
  TravelRouteContributor.java
  McDonaldsRouteContributor.java
  AgentSuspendStack.java

agent/skill/mcdonalds/
  McDonaldsSkillExecutor.java
  McDonaldsSession.java
  McDonaldsSessionStore.java
  McDonaldsIntent.java

agent/tool/impl/
  McDonaldsQueryTool.java

agent/memory/
  McDonaldsUserBindingStore.java
  McDonaldsBindOtpStore.java

service/sms/
  SmsVerificationService.java
  impl/（Provider 实现）

service/mcdonalds/
  McDonaldsOutcome.java
  McDonaldsQueryService.java
  McDonaldsOrderService.java
  PaymentQrService.java
  impl/McDonaldsApiClient.java

docs/design/
  mcdonalds-mcp-integration-design.md   # 本文档
  mcdonalds-mcp-implementation-plan.md  # 第三阶段
```

**修改（重构）**：

- `AgentMessageRouter.java` — 瘦身为编排器  
- `AgentRoute.java` / `RouteDecision.java` / `RouteContext.java`  
- `AgentDispatcher.java`  
- `MemoryClearHandler.java` — 清麦当劳绑定  
- `application.properties` — mcd.* / sms.* 配置  
- `pom.xml` — ZXing  

**不修改**：`SkillExecutor.java`、`TravelSkill.java`、`Skill.java`、`DidiSkillExecutor` 业务逻辑（仅抽取 RouteContributor）。

---

## 13. 测试策略

| 测试 | 内容 |
|------|------|
| `McDonaldsApiClientLiveTest` | 真 Token + 绑定手机；tools/list、query-meals |
| `McDonaldsSkillExecutorTest` | 状态机：Top3、改单、确认、我已支付 |
| `McDonaldsRouteContributorTest` | 快路、挂起滴滴 |
| `AgentSuspendStackTest` | push/pop |
| `McDonaldsQueryToolTest` | 只读 action；拒绝 write action |
| 手工 E2E | 外送下单完整链路；滴滴中断 → 麦当劳 → 恢复滴滴 |

---

## 14. 风险与缓解

| 风险 | 缓解 |
|------|------|
| 用户不愿粘贴 MCP Token | 绑定文案清晰；后续 v2 评估 OAuth（若平台开放） |
| 短信成本 / 刷接口 | OTP 冷却 + 日上限 + 失败锁定 |
| 600 req/min | Client 限流；Skill 缓存菜单短 TTL |
| LLM 误调写接口 | QueryTool 拒绝 + Skill 独占 write |
| 支付二维码无法在微信内打开 | 二维码 + H5 链接双通道 |
| 路由重构回归 | Contributor 抽取后跑全量 `AgentMessageRouterTest` + 滴滴/旅游用例 |
| 挂起栈与状态不一致 | SuspendFrame 只存 route+摘要，状态仍以各 SessionStore 为准 |

---

## 15. 已确认细节（2026-07-31）

| 问题 | 结论 |
|------|------|
| 手机号绑定 | **短信验证码** |
| 清空记忆 | **清除**手机号 + MCP Token 绑定 |
| 未选店问价 | **强制 McDonaldsSkill 选店** |
| MCP 用户身份 | **`Authorization: Bearer {MCP_TOKEN}`**（每用户自己的 Token） |

### 15.1 Implementation plan 前待选型（已确认 2026-07-31）

| 项 | 结论 |
|----|------|
| 短信（开发） | **固定验证码**（如 `123456`），`local` profile 不发真短信 |
| 短信（生产） | 后续再接阿里云/腾讯云等（按条计费，需企业资质） |
| Token 绑定 v1 | **文字引导 + 用户粘贴**；H5 引导页 v2 再做 |

---

## 16. 下一阶段

1. 编写 `docs/design/mcdonalds-mcp-implementation-plan.md`（Phase：路由抽取 → SMS → MCP Client → QueryTool → Skill → 支付二维码）  
2. 按 plan 编码  
