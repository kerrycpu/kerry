# 桌面微信扫码绑定 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 桌面通过「二维码 + ClawBot 发送绑定口令」绑定微信用户，持久化登录后以微信 `userId` 聊天。

**Architecture:** `DesktopBindService` 发 ticket / 确认 / 发 token；`DesktopBindHandler` 吃掉微信「绑定 xxx」；桌面 `BindGate` 出示二维码并轮询；`DesktopChatService` 用 Bearer token 解析 `wechatUserId`，拒绝未登录。

**Tech Stack:** Spring Boot、现有 ZXing（可复用）、React/Tauri 桌面、Redis 可选（一期可用 ConcurrentHashMap + 定时过期，重启丢 ticket 可接受；token 建议可配置落盘或 Redis）。

## Global Constraints

- 遵循 `docs/design/desktop-wechat-bind-design.md`
- 必须先绑定再聊；token 本地持久化；支持退出
- 绑定确认必须经 ClawBot 消息（拿到 `from_user_id`）
- `desktop.bind.public-base-url` 供手机访问（非 localhost）
- 本期不做历史同步、双向推送、长期记忆 UI
- Java 新增/修改 public API 补中文 Javadoc
- **不要擅自 git commit**（除非用户明确要求）

---

## File Structure

| 文件 | 职责 |
|------|------|
| `desktop/BindTicketStore.java` | ticket 生命周期 |
| `desktop/DesktopAuthStore.java` | desktopToken → wechatUserId |
| `desktop/DesktopBindService.java` | 创建会话、确认、查状态、颁发/吊销 token |
| `desktop/DesktopBindDtos.java`（或 records） | API 请求/响应 |
| `controller/DesktopBindController.java` | bind API + H5 页 |
| `agent/handler/impl/DesktopBindHandler.java` | 匹配「绑定」指令 |
| `desktop/DesktopChatRequest.java` | 增加 `desktopToken` 字段（或仅 Header） |
| `desktop/DesktopChatService.java` | 鉴权后 `userId = wechatUserId` |
| `application.properties` | `desktop.bind.public-base-url`、TTL |
| 测试：`DesktopBindServiceTest`、`DesktopBindHandlerTest` | |
| `desktop-app/src/desktopAuth.ts` | token 读写 |
| `desktop-app/src/BindGate.tsx` | 扫码绑定 UI |
| `desktop-app/src/HomeShell.tsx` / `main.tsx` / `App.tsx` | 门禁与请求带 token |
| `desktop-app/README.md` + 设计文档状态 | |

---

### Task 1: BindTicketStore + DesktopAuthStore + DesktopBindService（纯后端核心）

**Files:**
- Create: `src/main/java/com/example/demo/desktop/BindTicketStore.java`
- Create: `src/main/java/com/example/demo/desktop/DesktopAuthStore.java`
- Create: `src/main/java/com/example/demo/desktop/DesktopBindService.java`
- Create: `src/test/java/com/example/demo/desktop/DesktopBindServiceTest.java`
- Modify: `src/main/resources/application.properties`

**Interfaces:**
- Produces:
  - `record BindSession(String ticket, String bindPageUrl, Instant expiresAt)`
  - `enum BindStatus { PENDING, CONFIRMED, EXPIRED, UNKNOWN }`
  - `record BindStatusView(BindStatus status, String desktopToken, String wechatUserIdMasked)`
  - `DesktopBindService.createSession()`
  - `DesktopBindService.confirm(ticket, wechatUserId)` → boolean
  - `DesktopBindService.status(ticket)`
  - `DesktopBindService.resolveToken(desktopToken)` → Optional\<String wechatUserId\>
  - `DesktopBindService.revoke(desktopToken)`
  - Ticket：8+ 字符 URL-safe；TTL 默认 10min（`desktop.bind.ticket-ttl`）
  - Token：32+ 字节随机 hex；一期内存 ConcurrentHashMap 即可

- [ ] **Step 1: 写失败单测**

```java
@Test
void createSession_thenConfirm_returnsToken() {
    DesktopBindService svc = new DesktopBindService(
            new BindTicketStore(Duration.ofMinutes(10)),
            new DesktopAuthStore(),
            "http://192.168.1.10:8080");
    var session = svc.createSession();
    assertTrue(svc.confirm(session.ticket(), "wx-user-1"));
    var st = svc.status(session.ticket());
    assertEquals(BindStatus.CONFIRMED, st.status());
    assertNotNull(st.desktopToken());
    assertEquals(Optional.of("wx-user-1"), svc.resolveToken(st.desktopToken()));
}
```

- [ ] **Step 2: 跑测期望 FAIL**

Run: `mvn -q -Dtest=DesktopBindServiceTest test`  
Expected: 编译失败或测试失败

- [ ] **Step 3: 最小实现**

`createSession`：生成 ticket，`bindPageUrl = publicBaseUrl + "/api/desktop/bind/page?ticket=" + ticket`。  
`confirm`：ticket 存在且未过期则绑定 wechatUserId，生成 desktopToken 写入 AuthStore，ticket 标 CONFIRMED（一次性）。  
`status`：过期→EXPIRED；未确认→PENDING；已确认→带 token（可只在首次 status 返回 token，或每次 CONFIRMED 都返回同一 token——推荐 confirm 时生成并缓存于 ticket 记录，status 重复返回同一 token）。

- [ ] **Step 4: 跑测 PASS**

- [ ] **Step 5: 自检不 commit**

---

### Task 2: DesktopBindController（API + H5）+ 二维码

**Files:**
- Create: `src/main/java/com/example/demo/controller/DesktopBindController.java`
- Modify: `DesktopBindService`（可选：增加 `qrPng(ticket)` 或单独用已有 ZXing）
- Create/Reuse: 调用 `PaymentQrService.toPng(bindPageUrl)` **或** 抽 `service/QrPngService`（若不愿耦合麦当劳包，则新建薄 `QrPngService` 复制 ZXing 逻辑）
- Test: MockMvc 或服务级测 page HTML 含「绑定」

**Interfaces:**
- `POST /api/desktop/bind/session` → JSON `{ ticket, bindPageUrl, expiresAt }`
- `GET /api/desktop/bind/status?ticket=` → `{ status, desktopToken?, wechatUserIdMasked? }`
- `GET /api/desktop/bind/page?ticket=` → `text/html` 说明 + 大号口令 `绑定 {ticket}`
- `GET /api/desktop/bind/qr.png?ticket=` → `image/png`（桌面 `<img src>`）
- `GET /api/desktop/bind/me` Header `Authorization: Bearer <token>` → `{ wechatUserIdMasked }`
- `POST /api/desktop/bind/logout` Bearer → 204

- [ ] **Step 1: 实现 Controller + properties**

```properties
desktop.bind.public-base-url=http://127.0.0.1:8080
desktop.bind.ticket-ttl=PT10M
```

说明：真机扫码须改成局域网 IP。

- [ ] **Step 2: H5 页面**（简单 HTML 字符串即可）

文案：请打开微信 ClawBot，发送以下内容（勿改）：`绑定 {ticket}`

- [ ] **Step 3: 手工或 MockMvc 验证 session/status/page**

- [ ] **Step 4: 不 commit**

---

### Task 3: DesktopBindHandler（微信侧确认）

**Files:**
- Create: `src/main/java/com/example/demo/agent/handler/impl/DesktopBindHandler.java`
- Create: `src/test/java/com/example/demo/agent/handler/impl/DesktopBindHandlerTest.java`
- Modify: `HelpHandler` 帮助文案加一行「绑定 \<码\>」

**Interfaces:**
- `@Order(1)`（与 Help 同级，matches 更具体）
- `matches`: 文本 trim 后匹配正则 `(?i)^绑定\\s*([A-Za-z0-9_-]{6,})$` 或中文「绑定」+ ticket
- `handle`: `bindService.confirm(ticket, ctx.getFromUserId())`；成功/失败 `ctx.reply(...)`

- [ ] **Step 1: 单测 matches + confirm 成功/失败话术**

- [ ] **Step 2: 实现 Handler**

- [ ] **Step 3: `mvn -q -Dtest=DesktopBindHandlerTest,DesktopBindServiceTest test` PASS

---

### Task 4: 桌面聊天鉴权（token → wechatUserId）

**Files:**
- Modify: `DesktopChatRequest.java` — 增加 `String desktopToken`（可选字段）
- Modify: `DesktopChatService.java` — 无 token 或无效 → NDJSON error「请先扫码绑定微信」；有效则 `userId = wechatUserId`（**不再** `desktop:sessionId` 作为 Agent userId；`sessionId` 仅可留作客户端会话，不进记忆主键）
- Modify: `DesktopChatServiceTest.java` — 覆盖未登录拒绝、登录后 userId
- Modify: `DesktopChatController` 若需从 Header 读 token：同时支持 `Authorization: Bearer` 与 body `desktopToken`（Controller 合并进 request 或 Service 读 header）

推荐 Service 签名增加 `String bearerToken` 参数，Controller 解析 Header。

- [ ] **Step 1: 单测未带 token 返回错误事件**

- [ ] **Step 2: 实现鉴权与 userId 切换**

- [ ] **Step 3: 全量相关桌面单测 PASS

---

### Task 5: 前端 desktopAuth + BindGate

**Files:**
- Create: `desktop-app/src/desktopAuth.ts`
- Create: `desktop-app/src/BindGate.tsx`
- Modify: `desktop-app/src/HomeShell.tsx`
- Modify: `desktop-app/src/App.tsx` — fetch 带 `Authorization` / body token
- Modify: `desktop-app/src/main.tsx` — 浏览器/home 包一层门禁
- Modify: `desktop-app/src/index.css` — 绑定页简洁样式（非紫色主题）
- Modify: `desktop-app/src/BallShell.tsx` 或 chat 窗：无 token 时打开 chat 可提示（chat 内也可渲染 BindGate 简版）

**Interfaces:**
```ts
const TOKEN_KEY = 'desktop-agent-auth-token';
export function loadToken(): string | null
export function saveToken(token: string): void
export function clearToken(): void
```

`BindGate`:
1. mount → `POST /api/desktop/bind/session`
2. 显示 `<img src={apiBase + '/api/desktop/bind/qr.png?ticket=' + ticket}>` + 状态文字
3. 每 2s `GET status`；CONFIRMED → `saveToken` → `onBound()`
4. 已有 token 时先 `GET /me`，失败则清 token 重新绑

`HomeShell`: 无 token 只渲染 `BindGate`；有 token 渲染侧栏+聊天，侧栏底部「退出绑定」→ logout API + clearToken。

- [ ] **Step 1: 实现 auth + BindGate**

- [ ] **Step 2: 接入 HomeShell / App 请求头**

```ts
headers: {
  'Content-Type': 'application/json',
  ...(token ? { Authorization: `Bearer ${token}` } : {}),
}
```

- [ ] **Step 3: `npm run build` PASS**

---

### Task 6: README + 设计状态 + 手工验收清单

**Files:**
- Modify: `desktop-app/README.md`
- Modify: `docs/design/desktop-wechat-bind-design.md` 状态旁注

- [ ] **Step 1: README 写清**

1. 配置 `desktop.bind.public-base-url` 为手机可访问地址  
2. 启动后端 + `npm run tauri:dev:home`  
3. 扫码 → ClawBot 发绑定 → 桌面登录  

- [ ] **Step 2: `mvn -q -Dtest=DesktopBindServiceTest,DesktopBindHandlerTest,DesktopChatServiceTest test`**

- [ ] **Step 3: `cd desktop-app && npm run build`**

- [ ] **Step 4: 对照设计 §6 列出 MANUAL 验收项（不强制本机扫码完成）

---

## Self-Review (plan vs spec)

| Spec | Task |
|------|------|
| 二维码 + H5 + 绑定口令 | 2, 3, 5 |
| 记住登录 / 退出 | 1, 5 |
| 必须先绑定再聊 | 4, 5 |
| wechat userId 聊天 | 4 |
| public-base-url | 2, 6 |
| 不做历史/互推/记忆 UI | 全任务无 |

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-08-02-desktop-wechat-bind.md`.

**两种执行方式：**

1. **Subagent-Driven（推荐）** — 每 Task 子代理 + 审查  
2. **Inline Execution** — 本会话直接做  

要哪种？
