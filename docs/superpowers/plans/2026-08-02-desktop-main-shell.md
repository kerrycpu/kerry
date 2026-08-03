# 桌面主应用界面 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在现有悬浮球 + 快捷聊天之上，增加 ChatGPT Classic 式主应用窗（左侧历史 + 右侧对话），并支持双入口启动与浮层放大打开主界面。

**Architecture:** 三窗口：`main`（球）+ `chat`（快捷浮层）+ `home`（主壳）。会话历史用 `localStorage` 共享；`App` 改为可绑定 active session；`HomeShell` 管侧栏；`windowBridge` 统一创建/聚焦窗口。启动参数 `--home` 由 Rust 侧读取并暴露给前端。

**Tech Stack:** Tauri 2 + `@tauri-apps/api`、React 19、Vite 6。后端无改动。

## Global Constraints

- 遵循 `docs/design/desktop-main-shell-design.md` 已确认决策
- 悬浮球始终存在；单击只开快捷聊天
- 主应用入口：`--home` → 球 + `home` 同时出现
- 快捷聊天右上角 ↗ 打开/聚焦 `home`，并尽量选中当前会话
- 历史一期仅本地 `desktop-agent-chat-history-v1`
- 不新增 Java 后端接口
- **不要擅自 git commit**（除非用户明确要求）

---

## File Structure

| 文件 | 职责 |
|------|------|
| `desktop-app/src/chatTypes.ts` | 共享 `ChatMessage` / `ChatSession` 类型 |
| `desktop-app/src/chatHistory.ts` | 本地会话 store：读写、新建、切换、追加消息、迁移旧 sessionId |
| `desktop-app/scripts/check-chat-history.mjs` | 纯逻辑断言（无 vitest） |
| `desktop-app/src/windowBridge.ts` | `openOrFocusChat` / `openOrFocusHome` |
| `desktop-app/src/HomeShell.tsx` | 主应用布局：侧栏历史 + 右侧 `App` |
| `desktop-app/src/App.tsx` | 接 history store；浮层顶栏加 ↗ |
| `desktop-app/src/BallShell.tsx` | 启动时若 `--home` 则打开主界面；聊天打开逻辑可迁到 bridge |
| `desktop-app/src/main.tsx` | `?view=home` → `HomeShell` |
| `desktop-app/src/index.css` | 主壳侧栏 / 空态问候样式 |
| `desktop-app/src-tauri/src/lib.rs`（或 `main.rs`） | 命令 `should_open_home`：检查进程参数是否含 `--home` |
| `desktop-app/src-tauri/capabilities/default.json` | 增加 `home` 窗 + invoke 权限 |
| `desktop-app/package.json` | `tauri:dev:home` 脚本 |
| `desktop-app/README.md` | 双入口说明 |
| `docs/design/desktop-main-shell-design.md` | 进度一行（实现完成后） |

---

### Task 1: 本地会话 store（纯逻辑）

**Files:**
- Create: `desktop-app/src/chatTypes.ts`
- Create: `desktop-app/src/chatHistory.ts`
- Create: `desktop-app/scripts/check-chat-history.mjs`

**Interfaces:**
- Produces:
  - `HISTORY_KEY = 'desktop-agent-chat-history-v1'`
  - `OLD_SESSION_KEY = 'desktop-agent-session-id'`
  - `type ChatMessage` / `ChatSession` / `ChatHistoryState`
  - `loadHistory(): ChatHistoryState`
  - `saveHistory(state: ChatHistoryState): void`
  - `createSession(state): { state, sessionId }`
  - `setActiveSession(state, id): ChatHistoryState`
  - `upsertMessages(state, sessionId, messages, titleHint?): ChatHistoryState`
  - `titleFromFirstUserText(text: string): string`（截断约 24 字）

- [ ] **Step 1: 写类型与 store**

```ts
// chatTypes.ts
export type Role = 'user' | 'assistant';
export type MsgKind = 'text' | 'image' | 'audio' | 'file' | 'status';

export interface ChatMessage {
  id: string;
  role: Role;
  kind: MsgKind;
  content: string;
  fileName?: string;
  mediaUrl?: string;
  error?: boolean;
}

export interface ChatSession {
  id: string;
  title: string;
  updatedAt: number;
  messages: ChatMessage[];
}

export interface ChatHistoryState {
  sessions: ChatSession[];
  activeSessionId: string;
}
```

```ts
// chatHistory.ts — 关键签名（实现须兼容：无数据时新建空会话；存在 OLD_SESSION_KEY 时迁移）
export const HISTORY_KEY = 'desktop-agent-chat-history-v1';
export const OLD_SESSION_KEY = 'desktop-agent-session-id';

export function titleFromFirstUserText(text: string): string {
  const t = text.trim().replace(/\s+/g, ' ');
  if (!t) return '新聊天';
  return t.length > 24 ? `${t.slice(0, 24)}…` : t;
}

export function loadHistory(): ChatHistoryState { /* localStorage + migrate */ }
export function saveHistory(state: ChatHistoryState): void { /* JSON.stringify */ }
export function createSession(state: ChatHistoryState): { state: ChatHistoryState; sessionId: string } { /* ... */ }
export function setActiveSession(state: ChatHistoryState, id: string): ChatHistoryState { /* ... */ }
export function upsertMessages(
  state: ChatHistoryState,
  sessionId: string,
  messages: ChatMessage[],
  titleHint?: string,
): ChatHistoryState { /* 更新 messages/updatedAt；title 仍为「新聊天」且有 titleHint 则改标题 */ }
```

- [ ] **Step 2: 断言脚本**

`check-chat-history.mjs` 内联复制 `titleFromFirstUserText` / 纯状态变换函数做断言（或以动态 import 编译产物）。至少覆盖：

1. 空标题 →「新聊天」
2. 超长截断
3. `createSession` 后 `activeSessionId` 指向新 id
4. `upsertMessages` 更新 `updatedAt` 与标题

Run: `node desktop-app/scripts/check-chat-history.mjs`  
Expected: 全部 PASS，exit 0

- [ ] **Step 3: 自检（不 commit）**

确认 `chatHistory.ts` 无 DOM/Tauri 依赖（除 `localStorage` 读写可包一层，纯变换函数可单测）。

---

### Task 2: 窗口桥接 `openOrFocusHome` / Chat

**Files:**
- Create: `desktop-app/src/windowBridge.ts`
- Modify: `desktop-app/src/BallShell.tsx`（聊天打开改为调用 bridge，避免重复）
- Modify: `desktop-app/src-tauri/capabilities/default.json`

**Interfaces:**
- Consumes: `@tauri-apps/api` WebviewWindow；现有 `geometry.ts` 的 `CHAT_W/H`、`chatWindowNearBall`
- Produces:
  - `CHAT_LABEL = 'chat'`
  - `HOME_LABEL = 'home'`
  - `openOrFocusChat(nearBall?: boolean): Promise<void>`
  - `openOrFocusHome(opts?: { focusSessionId?: string }): Promise<void>`
  - Home 窗：`url: '/?view=home'`（若带 session：`/?view=home&session=<id>`），约 `1100×720`，`decorations: true`，`transparent: false`，`alwaysOnTop: false`，`skipTaskbar: false`

- [ ] **Step 1: 实现 `windowBridge.ts`**

`openOrFocusHome`：

```ts
export const HOME_LABEL = 'home';

export async function openOrFocusHome(opts?: { focusSessionId?: string }): Promise<void> {
  if (opts?.focusSessionId) {
    localStorage.setItem('desktop-agent-focus-session', opts.focusSessionId);
  }
  const existing = await WebviewWindow.getByLabel(HOME_LABEL);
  if (existing) {
    await existing.unminimize();
    await existing.show();
    await existing.setFocus();
    return;
  }
  const q = opts?.focusSessionId
    ? `/?view=home&session=${encodeURIComponent(opts.focusSessionId)}`
    : '/?view=home';
  const home = new WebviewWindow(HOME_LABEL, {
    title: '306 Agent',
    url: q,
    width: 1100,
    height: 720,
    minWidth: 800,
    minHeight: 560,
    resizable: true,
    decorations: true,
    transparent: false,
    alwaysOnTop: false,
    skipTaskbar: false,
    focus: true,
    visible: true,
    dragDropEnabled: false,
  });
  await waitCreated(home);
}
```

把 `BallShell` 里创建 chat 的逻辑抽到 `openOrFocusChat`（保持贴边半隐藏行为）。

- [ ] **Step 2: capabilities 增加 `home`**

```json
"windows": ["main", "chat", "home"]
```

- [ ] **Step 3: 手工验证（tauri:dev）**

在球窗控制台（或临时按钮）调用 `openOrFocusHome()`，应出现带标题栏的主窗。关窗后再调应能再开。

---

### Task 3: `App` 接入 history + 浮层 ↗

**Files:**
- Modify: `desktop-app/src/App.tsx`
- Modify: `desktop-app/src/chatTypes.ts`（若类型从 App 迁出，同步 import）
- Modify: `desktop-app/src/index.css`（↗ 按钮样式）

**Interfaces:**
- Consumes: `loadHistory` / `saveHistory` / `upsertMessages` / `setActiveSession`；`openOrFocusHome`
- Produces: `AppProps` 扩展：
  - `embedded?: boolean`（已有）
  - `shell?: 'float' | 'home'`（可选；float 显示 ✕+↗，home 可隐藏浮层顶栏或简化）
  - `sessionId?: string` + `onSessionConsumed?` — 或由 App 内部订阅 history 的 `activeSessionId`
  - 推荐：**App 内部**读 `loadHistory().activeSessionId` 与对应 messages；`useEffect` 在 `messages` 变化时 `upsertMessages` + `saveHistory`；监听 `storage` 与自定义事件 `desktop-history-changed` 以同步多窗

- [ ] **Step 1: 抽出类型到 `chatTypes.ts`，App 改 import**

- [ ] **Step 2: 会话绑定**

```ts
// 伪代码要点
const [sessionId, setSessionId] = useState(() => loadHistory().activeSessionId);
const [messages, setMessages] = useState(() => {
  const h = loadHistory();
  return h.sessions.find((s) => s.id === sessionId)?.messages ?? [];
});

useEffect(() => {
  const h = upsertMessages(loadHistory(), sessionId, messages);
  saveHistory(h);
  window.dispatchEvent(new Event('desktop-history-changed'));
}, [sessionId, messages]);

useEffect(() => {
  const sync = () => {
    const h = loadHistory();
    if (h.activeSessionId !== sessionId) {
      setSessionId(h.activeSessionId);
      setMessages(h.sessions.find((s) => s.id === h.activeSessionId)?.messages ?? []);
    }
  };
  window.addEventListener('storage', sync);
  window.addEventListener('desktop-history-changed', sync);
  return () => {
    window.removeEventListener('storage', sync);
    window.removeEventListener('desktop-history-changed', sync);
  };
}, [sessionId]);
```

注意：避免「自己 save → 自己 sync」死循环：sync 时若 messages 深比较相等则跳过；或 save 时用 ref 标记。

首次用户文本发送后：若会话 title 为「新聊天」，用 `titleFromFirstUserText` 更新。

- [ ] **Step 3: 浮层顶栏按钮**

`embedded` 时 header 右侧：`↗`（`openOrFocusHome({ focusSessionId: sessionId })`）+ 现有 `✕`。

- [ ] **Step 4: 验证**

浮层发一条消息 → 刷新浮层仍在（history 已存）→ 点 ↗ 能开主窗（主窗 UI 在 Task 4）。

---

### Task 4: `HomeShell` 主界面

**Files:**
- Create: `desktop-app/src/HomeShell.tsx`
- Modify: `desktop-app/src/main.tsx`
- Modify: `desktop-app/src/index.css`

**Interfaces:**
- Consumes: `chatHistory`、`App`
- Produces: 左侧列表 + 「新聊天」；右侧 `<App shell="home" />`（或等价 props）

- [ ] **Step 1: 实现 `HomeShell`**

```tsx
export default function HomeShell() {
  const [history, setHistory] = useState(loadHistory);

  const refresh = () => setHistory(loadHistory());

  useEffect(() => {
    const onChange = () => refresh();
    window.addEventListener('storage', onChange);
    window.addEventListener('desktop-history-changed', onChange);
    // 处理 URL ?session= 或 localStorage focus key
    const params = new URLSearchParams(location.search);
    const focus = params.get('session') || localStorage.getItem('desktop-agent-focus-session');
    if (focus) {
      const next = setActiveSession(loadHistory(), focus);
      saveHistory(next);
      localStorage.removeItem('desktop-agent-focus-session');
      setHistory(next);
      window.dispatchEvent(new Event('desktop-history-changed'));
    }
    return () => { /* remove listeners */ };
  }, []);

  function onNewChat() {
    const { state } = createSession(loadHistory());
    saveHistory(state);
    setHistory(state);
    window.dispatchEvent(new Event('desktop-history-changed'));
  }

  function onSelect(id: string) {
    const state = setActiveSession(loadHistory(), id);
    saveHistory(state);
    setHistory(state);
    window.dispatchEvent(new Event('desktop-history-changed'));
  }

  const sessions = [...history.sessions].sort((a, b) => b.updatedAt - a.updatedAt);

  return (
    <div className="home-shell">
      <aside className="home-sidebar">
        <div className="home-sidebar-top">
          <div className="home-brand">306 Agent</div>
          <button type="button" className="home-new-chat" onClick={onNewChat}>新聊天</button>
        </div>
        <nav className="home-session-list">
          {sessions.map((s) => (
            <button
              key={s.id}
              type="button"
              className={s.id === history.activeSessionId ? 'active' : ''}
              onClick={() => onSelect(s.id)}
            >
              {s.title}
            </button>
          ))}
        </nav>
        <div className="home-user">
          <div className="home-user-avatar" />
          <div>
            <div className="home-user-name">本地用户</div>
            <div className="home-user-sub">桌面版</div>
          </div>
        </div>
      </aside>
      <main className="home-main">
        <App key={history.activeSessionId} />
      </main>
    </div>
  );
}
```

空态文案可改为「我们先从哪里开始呢？」（仅 home；float 可保留原欢迎语）——通过 `App` 增加可选 `emptyTitle` prop，或 CSS/条件。

- [ ] **Step 2: `main.tsx` 路由**

```ts
function isHomeView(): boolean {
  const params = new URLSearchParams(window.location.search);
  if (params.get('view') === 'home') return true;
  try { return getCurrentWindow().label === 'home'; } catch { return false; }
}

// Root:
// !tauri → 默认 HomeShell（浏览器调试主界面）或 App；推荐：无 view 时 HomeShell，?view=chat 时 App
// tauri + home → HomeShell + body class mode-home
// tauri + chat → App embedded
// else → BallShell
```

- [ ] **Step 3: CSS**

浅灰侧栏、选中项浅底圆角、主区白底；避免紫色主题。参考设计图：简洁列表，无卡片堆叠。

- [ ] **Step 4: 验证**

浏览器 `http://localhost:5173/?view=home`：侧栏 + 聊天；新聊天 / 切换列表生效。

---

### Task 5: `--home` 启动参数

**Files:**
- Modify: `desktop-app/src-tauri/src/lib.rs`（若项目用 `main.rs` 则改对应入口；以仓库实际文件为准）
- Modify: `desktop-app/src/BallShell.tsx`
- Modify: `desktop-app/package.json`
- Modify: `desktop-app/src-tauri/capabilities/default.json`（allow 该 command）

**Interfaces:**
- Produces: Tauri command

```rust
#[tauri::command]
fn should_open_home() -> bool {
    std::env::args().any(|a| a == "--home")
}
```

注册到 `invoke_handler`。capabilities 增加对应 permission（Tauri 2 自动生成或手写 `allow-should-open-home`）。

- [ ] **Step 1: 实现并注册 command**

- [ ] **Step 2: BallShell mount**

```ts
useEffect(() => {
  void (async () => {
    try {
      const open = await invoke<boolean>('should_open_home');
      if (open) await openOrFocusHome();
    } catch (e) {
      console.warn('should_open_home', e);
    }
  })();
}, []);
```

- [ ] **Step 3: npm script**

```json
"tauri:dev:home": "tauri dev -- --home"
```

（若 CLI 吞参数，改为 `tauri dev --args --home` 或查 Tauri 2 文档；以实际能传到 `std::env::args` 为准。）

- [ ] **Step 4: 验证**

`npm run tauri:dev` → 仅球  
`npm run tauri:dev:home` → 球 + 主界面

---

### Task 6: README + 设计文档进度 + 端到端验收

**Files:**
- Modify: `desktop-app/README.md`
- Modify: `docs/design/desktop-main-shell-design.md`（状态旁注「已实现」或进度勾选）

- [ ] **Step 1: README 写清双入口**

- 悬浮球：`npm run tauri:dev`
- 主界面：`npm run tauri:dev:home`
- 浮层 ↗ 打开主界面
- 历史在本地

- [ ] **Step 2: 对照设计 §7 验收清单逐条手工测**

1. 仅球启动 / 点球开快捷聊天  
2. `--home` 球+主界面  
3. ↗ 打开主界面且历史可见  
4. 新聊天 + 切换；浮层与主界面共用  
5. 主界面可最大化；球仍可开快捷聊天  
6. 流式回复正常  

- [ ] **Step 3: `npm run build`（desktop-app）通过**

Run: `cd desktop-app && npm run build`  
Expected: tsc + vite build 成功

---

## Self-Review (plan vs spec)

| Spec 要求 | Task |
|-----------|------|
| 三窗口 main/chat/home | Task 2, 4, 5 |
| 球始终在、单击快捷聊天 | 既有 + Task 2/5 不破坏 |
| 主应用快捷方式 / `--home` | Task 5 |
| 浮层 ↗ | Task 3 |
| 左侧历史 + 新聊天 | Task 4 |
| 本地共享历史 | Task 1, 3, 4 |
| 后端不改 | 全任务无 Java |
| 验收 6 条 | Task 6 |

无 TBD 占位；类型名 `ChatHistoryState` 在 Task 1/3/4 一致；窗口 label `home` 一致。

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-08-02-desktop-main-shell.md`.

**两种执行方式：**

1. **Subagent-Driven（推荐）** — 每个 Task 派一个子代理，Task 之间我做审查  
2. **Inline Execution** — 本会话按 Task 顺序直接实现，关键节点停下来给你看  

要哪种？
