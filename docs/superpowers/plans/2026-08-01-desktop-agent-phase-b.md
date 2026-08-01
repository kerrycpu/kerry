# Desktop Agent Phase B Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 电脑端文字聊天 + NDJSON 流式出字，复用现有 Agent（路由 / Skill / ChatHandler），不接语音与文件。

**Architecture:** 新增 `desktop` 接入层（HTTP）。把「发消息给用户」从硬绑 `ILinkClient` 抽到 `ReplySender`，桌面用 `DesktopStreamingReplySender` 把每次 `sendText` 写成 NDJSON（`status` / `delta` / `done` / `error`）。第一期不做 LLM token 级流式，而是在回复落盘到 sender 后按块写出 `delta`（打字机效果）。前端先用 Vite+React 浏览器页验收，Tauri 打包放到后续。

**Tech Stack:** Java 21, Spring Boot WebMvc, JUnit 5, Mockito, Vite + React (TypeScript)

**设计文档:** `docs/design/desktop-agent-design.md`（范围：Phase B）

## Global Constraints

- Javadoc 中文；public/protected 方法补全 `@param` / `@return`
- 分层：接入 `desktop/` + `controller/` → `AgentDispatcher` → Handler/Skill；不在 Controller 写业务编排
- 不改微信 iLink 主链路行为（`dispatch(WeixinMessage, ILinkClient)` 仍可用）
- Phase B **不做**：语音 WebSocket、文件上传/下载、Tauri 原生保存、真实 LLM token stream
- 桌面 `userId` 约定：`desktop:` + 客户端会话 ID（body 字段 `sessionId`）
- 分支：从 `feature/skill-workflow` 开 `feature/desktop-agent`

---

## File Structure

| Path | Responsibility |
|------|----------------|
| `agent/ReplySender.java` | 已有；保持不变 |
| `agent/DesktopStreamingReplySender.java`（Create） | 桌面 NDJSON 写出 + Recording 兼容 |
| `agent/AgentContext.java`（Modify） | 持有 `ReplySender`；`reply()` 走 sender |
| `agent/AgentDispatcher.java`（Modify） | 新增 `dispatchText(userId, text, ReplySender)` |
| `service/reply/ReplyService.java`（Modify） | 增加基于 `ReplySender` 的发送重载；桌面默认纯文字 |
| `agent/memory/ContextMemory.java`（Modify） | 绑定/取回 `ReplySender`（或保留 client 时兼容） |
| `agent/handler/impl/ChatHandler.java`（Modify） | 出站图片/文件走 `ReplySender` |
| `desktop/DesktopChatService.java`（Create） | 一轮桌面对话编排 |
| `desktop/DesktopNdjson.java`（Create） | NDJSON 事件模型与序列化 |
| `controller/DesktopChatController.java`（Create） | `POST /api/desktop/chat/stream` |
| `config/DesktopCorsConfig.java`（Create） | 放行 localhost Vite |
| `desktop-app/`（Create） | 最小聊天 UI（流式消费） |
| 对应 `src/test/...` | 单元/MockMvc 测试 |

```
浏览器 Vite (:5173)
    │  POST /api/desktop/chat/stream  (NDJSON)
    ▼
DesktopChatController
    ▼
DesktopChatService
    ▼
AgentDispatcher.dispatchText(userId, text, DesktopStreamingReplySender)
    ├── AgentMessageRouter → Skill（ReplySender）
    └── ChatHandler → LlmService.chat → ReplyService → ReplySender
```

---

### Task 1: 分支 + NDJSON 事件模型

**Files:**
- Create: `src/main/java/com/example/demo/desktop/DesktopNdjson.java`
- Test: `src/test/java/com/example/demo/desktop/DesktopNdjsonTest.java`

**Interfaces:**
- Produces: `DesktopNdjson.status(String)`, `delta(String)`, `done(String)`, `error(String)`；`toLine()` 返回单行 JSON（无换行）+ `\n`

- [ ] **Step 1:** 建分支

```powershell
cd D:\xly\306-token
git switch feature/skill-workflow
git switch -c feature/desktop-agent
```

- [ ] **Step 2:** 写失败测试

```java
@Test
void status_line_is_single_ndjson() {
    String line = DesktopNdjson.status("thinking").toLine();
    assertTrue(line.endsWith("\n"));
    assertTrue(line.contains("\"type\":\"status\""));
    assertTrue(line.contains("\"message\":\"thinking\""));
}
```

- [ ] **Step 3:** 实现 `DesktopNdjson` record（字段：`type`, `message`, `content` 按 type 选用）

事件约定：

| type | 字段 | 含义 |
|------|------|------|
| `status` | `message` | 阶段提示，如 `accepted` / `routing` / `thinking` |
| `delta` | `content` | 增量文字 |
| `done` | `content` | 本轮完整文字（可与已推 delta 相同） |
| `error` | `message` | 错误说明 |

- [ ] **Step 4:** `mvn -q -Dtest=DesktopNdjsonTest test` 通过

---

### Task 2: DesktopStreamingReplySender

**Files:**
- Create: `src/main/java/com/example/demo/agent/DesktopStreamingReplySender.java`
- Test: `src/test/java/com/example/demo/agent/DesktopStreamingReplySenderTest.java`

**Interfaces:**
- Consumes: `DesktopNdjson`, `java.io.Writer` 或 `Consumer<String>` 行写出
- Produces: `ReplySender` 实现；`sendText` → 按块写 `delta`，并累计完整回复；`finish()` → 写 `done`；图片/文件写一条 `status` 说明（Phase B 不传二进制）

- [ ] **Step 1:** 测试：`sendText` 两次后 `finish()`，写出多行 delta + 一行 done，done.content 为拼接全文

```java
@Test
void sendText_emitsDeltasAndDone() throws Exception {
    StringWriter sw = new StringWriter();
    var sender = new DesktopStreamingReplySender(sw::write, 8); // chunkSize=8
    sender.sendText("u1", "你好世界ABCDEF");
    sender.finish();
    String out = sw.toString();
    assertTrue(out.contains("\"type\":\"delta\""));
    assertTrue(out.contains("\"type\":\"done\""));
}
```

- [ ] **Step 2:** 实现类（线程不安全，单请求一实例；`IOException` 包装为与 `ReplySender` 一致）

- [ ] **Step 3:** `mvn -q -Dtest=DesktopStreamingReplySenderTest test` 通过

---

### Task 3: AgentContext / ReplyService 解耦到 ReplySender

**Files:**
- Modify: `src/main/java/com/example/demo/agent/AgentContext.java`
- Modify: `src/main/java/com/example/demo/service/reply/ReplyService.java`
- Modify: `src/main/java/com/example/demo/agent/IlinkReplySender.java`（如需）
- Modify: `src/main/java/com/example/demo/agent/RecordingReplySender.java` — 增加 `wrap(ReplySender delegate)`
- Modify tests that construct `AgentContext` with only `ILinkClient`

**Interfaces:**
- Produces: `AgentContext` 构造可接受 `(userId, content, ReplySender, ...)`；保留从 `ILinkClient` 的便利构造：`IlinkReplySender.from(client)`
- Produces: `ReplyService.replyPreferringVoice(userId, ReplySender sender, text, preferVoice, voiceOverride)`  
  - 当 `sender` **不是** iLink 通道时：忽略 TTS，直接 `sender.sendText`（桌面 Phase B）
  - 判断方式：新增 `ReplySender.supportsVoiceFile()` 默认 `false`；`IlinkReplySender` 返回 `true`

- [ ] **Step 1:** 给 `ReplySender` 增加默认方法：

```java
default boolean supportsVoiceFile() { return false; }
```

`IlinkReplySender` 覆盖为 `true`。

- [ ] **Step 2:** `AgentContext` 内部存 `ReplySender replySender`；`getClient()` 标记 `@Deprecated` 仅微信路径保留——若现有代码大量 `getClient()`，改为：

```java
public ReplySender getReplySender() { return replySender; }
/** @deprecated 仅兼容旧调用；桌面路径可能为 null */
public ILinkClient getClient() { return client; }
```

更干净的做法（本 Task 采用）：`AgentContext` **同时**保留 `ILinkClient client`（可为 null）与非空 `ReplySender replySender`；微信构造时两者都有；桌面构造时 `client=null`，`replySender=DesktopStreamingReplySender`。

```java
public void reply(String text) throws IOException {
    replySender.sendText(fromUserId, text);
    // trace 逻辑保持
}
```

- [ ] **Step 3:** `ReplyService`：若 `!sender.supportsVoiceFile()` 或 `client==null`，只发文字。

- [ ] **Step 4:** `RecordingReplySender.wrap(ReplySender)` 供 Skill 桌面路径使用。

- [ ] **Step 5:** 跑现有相关测试：

```powershell
mvn -q -Dtest=ChatHandlerTest,ReplyServiceTest,SkillExecutorTest test
```

Expected: PASS（必要时小改构造参数）

---

### Task 4: AgentDispatcher.dispatchText

**Files:**
- Modify: `src/main/java/com/example/demo/agent/AgentDispatcher.java`
- Modify: `src/main/java/com/example/demo/agent/handler/impl/ChatHandler.java`（出站改 `getReplySender()`）
- Test: `src/test/java/com/example/demo/agent/AgentDispatcherDesktopTest.java`

**Interfaces:**
- Produces:

```java
/**
 * 桌面/非微信文字入口：路由 + Handler，回复走 ReplySender。
 */
public void dispatchText(String userId, String text, ReplySender sender) throws IOException
```

行为对齐现有 `dispatch` 的文字分支：

1. `traceRecorder.begin`
2. 构造 `AgentContext`（无图/语音/文件）
3. `messageRouter.route` → `dispatchRoutedSkill` 使用 `RecordingReplySender` 包装传入的 `sender`（不要再 `IlinkReplySender.from(client)`）
4. 否则 Handler 链
5. `traceRecorder.finish`

把 `dispatchRoutedSkill` 改为接收 `ReplySender` 而不是 `ILinkClient`。原微信 `dispatch` 调用处改为 `RecordingReplySender.wrap(IlinkReplySender.from(client))` 或等价。

- [ ] **Step 1:** 单测：mock `AgentMessageRouter` 返回 `CHAT`，mock 一个 matches-all Handler，断言 `sender.sendText` 被调用（或注入 spy ReplySender）

- [ ] **Step 2:** 实现 `dispatchText`，抽取与微信路径共享的私有方法，避免复制粘贴两份路由逻辑

- [ ] **Step 3:** ChatHandler / ImageFlow 超时回调里凡 `ctx.getClient().send*` 改为 `ctx.getReplySender().send*`（超时回调若只有 client，改为捕获 replySender）

- [ ] **Step 4:** `mvn -q -Dtest=AgentDispatcherDesktopTest,ChatHandlerTest test` 通过

---

### Task 5: DesktopChatService + Controller（NDJSON 流）

**Files:**
- Create: `src/main/java/com/example/demo/desktop/DesktopChatService.java`
- Create: `src/main/java/com/example/demo/controller/DesktopChatController.java`
- Create: `src/main/java/com/example/demo/config/DesktopCorsConfig.java`
- Test: `src/test/java/com/example/demo/controller/DesktopChatControllerTest.java`

**Interfaces:**
- Request body:

```json
{ "sessionId": "abc", "message": "今天天气怎么样" }
```

- `userId` = `"desktop:" + sessionId`
- Response: `Content-Type: application/x-ndjson;charset=UTF-8`
- 使用 `StreamingResponseBody`（或 `ResponseBodyEmitter`）在调用线程写流

Controller 骨架：

```java
@PostMapping(value = "/chat/stream", produces = "application/x-ndjson")
public ResponseEntity<StreamingResponseBody> stream(@RequestBody DesktopChatRequest req) {
    StreamingResponseBody body = out -> desktopChatService.streamChat(req, out);
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "no-cache")
        .contentType(MediaType.parseMediaType("application/x-ndjson"))
        .body(body);
}
```

`DesktopChatService.streamChat`：

1. 校验 `sessionId` / `message` 非空
2. 写 `status:accepted`
3. 构造 `DesktopStreamingReplySender`
4. 写 `status:thinking`
5. `dispatcher.dispatchText(userId, message, sender)`
6. `sender.finish()`（若 dispatch 内已发完文字）
7. catch → 写 `error`

CORS：允许 `http://localhost:5173`、`http://127.0.0.1:5173`，methods GET/POST/OPTIONS，headers `*`。

- [ ] **Step 1:** MockMvc 测试：mock `AgentDispatcher`，调用接口，断言响应包含 `status` 与 `done`（或 delta）

- [ ] **Step 2:** 实现 Service + Controller + Cors

- [ ] **Step 3:** `mvn -q -Dtest=DesktopChatControllerTest test` 通过

---

### Task 6: 最小前端（浏览器验收 Phase B）

**Files:**
- Create: `desktop-app/package.json`
- Create: `desktop-app/vite.config.ts`（proxy `/api` → `http://127.0.0.1:8080` 可选）
- Create: `desktop-app/index.html`
- Create: `desktop-app/src/main.tsx`
- Create: `desktop-app/src/App.tsx`（会话 ID、输入框、消息列表、流式拼接）
- Create: `desktop-app/README.md`（如何 `npm i` / `npm run dev`）

**行为：**

- 启动时生成 `sessionId`（`crypto.randomUUID()`），`localStorage` 持久化
- 发送时 `fetch('/api/desktop/chat/stream', { method:'POST', body, headers })`
- 用 `ReadableStream` 按行解析 NDJSON，`delta` 追加到当前助手气泡，`done` 定稿，`error` 标红
- **不引入 Tauri**（Phase B）

- [ ] **Step 1:** scaffold Vite React-TS
- [ ] **Step 2:** 实现流式聊天 UI（单页即可）
- [ ] **Step 3:** 本地联调：后端 `mvn spring-boot:run` + `npm run dev`，发「你好」能看到逐段出字

---

### Task 7: 文档同步

**Files:**
- Modify: `docs/design/desktop-agent-design.md` — 标记 Phase B 已选定；补充接口契约与 `userId` 规则
- Modify: `docs/架构规范.md` — 接入层增加 `desktop/` 一行
- Modify: `docs/ARCHITECTURE.md` — 可选短节「桌面接入」

- [ ] 文档与实现一致
- [ ] 自检：语音/文件未出现在 Phase B 交付清单

---

### Task 8: 回归

- [ ] `mvn -q test`（或至少：Desktop* + ChatHandlerTest + ReplyServiceTest + AgentDispatcherDesktopTest + SkillExecutorTest）
- [ ] 手工：浏览器对话一轮 + Skill 一句（如「帮我查北京天气」）确认 Tool 仍工作且前端有流式字
- [ ] 确认微信路径未回归（有环境则发一条微信；无则依赖单测）

---

## Spec coverage（自检）

| Phase B 需求 | Task |
|--------------|------|
| 文字聊天复用 Agent | 4, 5 |
| NDJSON 流式出字 | 1, 2, 5, 6 |
| 不接语音/文件 | Global + Task 7 |
| CORS / 本地联调 | 5, 6 |
| 与 iLink 解耦回复 | 3 |

## 非目标（明确不做）

- `/api/desktop/voice-call/ws`
- 文件 upload / generated download
- Tauri `save_*` 命令
- LLM 真正的 token streaming（`LlmClient` 改造）— 可列为 Phase B.1

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-08-01-desktop-agent-phase-b.md`.

**Two execution options:**

1. **Subagent-Driven（推荐）** — 每个 Task 开一个子代理，Task 间复查  
2. **Inline Execution** — 本会话按 Task 连续做，关键节点停顿确认  

Which approach?
