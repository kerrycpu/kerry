# 桌面端主应用界面设计

> 状态：**已实现**（2026-08-02）  
> 前置：`docs/design/desktop-floating-ball-design.md`、`docs/design/desktop-agent-design.md`  
> 形态：**方案 A** — 三窗口（球 + 快捷聊天 + 主应用）

## 1. 目标

提供两种启动入口：

1. **悬浮球快捷方式**：始终置顶球；单击打开快捷聊天浮层。
2. **主应用快捷方式**：ChatGPT Classic 式主界面（左侧历史 + 右侧对话），同时悬浮球仍在。

快捷聊天右上角提供放大箭头，打开或聚焦主应用界面。

## 2. 已确认决策

| 项 | 选择 |
|----|------|
| 窗口形态 | **三窗口**：`main`（球）+ `chat`（快捷聊天）+ `home`（主应用） |
| 悬浮球 | **始终存在**；单击只开快捷聊天，不直接开主界面 |
| 主应用启动 | `--home`（或主应用快捷方式）：启动时球 + 主界面同时出现 |
| 浮层 → 主界面 | 快捷聊天右上角 ↗：创建/聚焦 `home`，并关闭快捷聊天（豆包式） |
| 历史存储 | 一期 **本地 `localStorage`**；浮层与主界面共用 |
| 后端 | **不改动**；继续用现有 `sessionId` + `/api/desktop/chat/stream` |
| 主窗样式 | 系统标题栏、可缩放/最大化、任务栏可见、**非** alwaysOnTop |

## 3. 交互

### 3.1 悬浮球（label: `main`）

- 行为保持现有设计：拖动、贴边半隐藏、单击打开/聚焦 `chat`。
- 不负责打开主应用（主应用由快捷方式或浮层 ↗ 打开）。

### 3.2 快捷聊天（label: `chat`，`?view=chat`）

- 保持透明无边框浮层样式。
- 顶栏增加 **↗（放大）**：调用 `openOrFocusHome()`，成功后**关闭**本快捷聊天窗。
- 关闭 ✕ 行为不变；球仍在。

### 3.3 主应用（label: `home`，`?view=home`）

- 约 1100×720（可调），有系统装饰栏，可最大化。
- **左侧栏**：
  - 顶部「新聊天」
  - 历史会话列表（按 `updatedAt` 倒序）
  - 底部用户区：头像 + 显示名；点击进入个人资料编辑（见 `desktop-user-profile-design.md`）
- **右侧主区**：
  - 无消息：居中问候语 + 输入框（参考 ChatGPT Classic）
  - 有消息：对话流 + 底部输入
- 复用现有聊天能力（文本流、附件、语音等），通过共享会话存储切换 `sessionId` / 消息。

### 3.4 启动入口

| 入口 | 行为 |
|------|------|
| 默认 / 悬浮球快捷方式 | 仅启动球窗 |
| 主应用快捷方式 / `--home` | 启动球窗，并自动创建/显示 `home` |
| 开发调试 | 浏览器非 Tauri：可直接渲染主壳或聊天页（按 URL `view`） |

### 3.5 放大联动

- 从快捷聊天点 ↗：打开/聚焦主界面，尽量选中**当前正在聊的会话**，然后关闭快捷聊天窗。
- 若主界面已存在：`show` + `setFocus`，并通知切换到目标会话（可通过 URL query、localStorage 当前会话指针，或 Tauri 事件）。

## 4. 数据模型（本地）

```ts
interface ChatSession {
  id: string;           // 即发给后端的 sessionId
  title: string;        // 首条用户文本截断，默认「新聊天」
  updatedAt: number;    // ms
  messages: ChatMessage[];
}

interface ChatHistoryStore {
  sessions: ChatSession[];
  activeSessionId: string;
}
```

- Key：如 `desktop-agent-chat-history-v1`
- 「新聊天」：新建 `id`，设为 active，清空右侧消息视图
- 发消息成功后：写入 messages，更新 `title`（若仍为默认）与 `updatedAt`
- 兼容：若仅有旧 key `desktop-agent-session-id`，迁移为单会话写入新 store

## 5. 技术要点

### 5.1 前端路由（`main.tsx`）

| 条件 | 渲染 |
|------|------|
| 默认球窗 | `BallShell` |
| `?view=chat` | `App`（浮层模式 `embedded`） |
| `?view=home` | `HomeShell`（侧栏 + 聊天） |

### 5.2 主要模块

| 模块 | 职责 |
|------|------|
| `HomeShell.tsx` | 主应用布局：侧栏 + 主区 |
| `chatHistory.ts`（或同类） | 会话 CRUD、active 指针、localStorage 读写 |
| `windowBridge.ts`（可选） | `openOrFocusHome` / `openOrFocusChat` 共用逻辑 |
| `App.tsx` | 支持受控 `sessionId` + 消息读写回调，或内部接 history store |
| `BallShell.tsx` | 启动时若检测到 `--home` / 启动标记则打开 home |
| `tauri.conf` / capabilities | 增加 `home` 窗权限；开发脚本可加 `tauri:dev:home` |

### 5.3 启动参数

- 推荐：进程参数 `--home`，球窗启动后读取并打开主界面。
- 开发期可用 npm script：`tauri:dev`（仅球）、`tauri:dev:home`（球+主界面）。
- 打包后可用两个快捷方式：同一 exe，主应用快捷方式带 `--home`。

### 5.4 后端

无改动。每个会话继续用独立 `sessionId` 调现有桌面 API。

## 6. 一期不做

- 服务端会话列表 / 多端同步
- 历史删除/重命名的复杂管理（可选：侧栏仅「新聊天」+列表切换；删除可二期）
- 系统托盘、开机自启、全局热键
- 主界面内再嵌一套悬浮球开关（球本身始终可点）
- 多账号 / 登录体系

## 7. 验收标准

1. 悬浮球入口：启动只有球；点球开快捷聊天。
2. 主应用入口 / `--home`：球与主界面同时出现。
3. 快捷聊天 ↗：打开或聚焦主界面；左侧可见历史。
4. 「新聊天」与点击历史项可切换；浮层与主界面共用历史。
5. 主界面有系统标题栏、可最大化；球仍可打开快捷聊天。
6. 聊天发送/流式回复与现网能力一致。

## 8. 风险与注意

- **多 WebView 的 localStorage**：同 origin 下一般共享；切换会话时注意勿用仅内存的单例状态不同步。优先以 localStorage + `storage` 事件或显式 reload active 为准。
- **单实例**：若用户连开两个快捷方式，需确认 Tauri 是否多开进程；一期允许简单多开，二期再加单实例插件。
- **App 重构面**：尽量让 `App` 可注入 session/messages，避免复制一整份聊天页。
