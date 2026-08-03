# 桌面端悬浮球设计

> 状态：**已确认改版**（2026-08-02）— 豆包式双窗口  
> 前置：`docs/design/desktop-agent-design.md`、`docs/design/desktop-media-voice-design.md`  
> 延伸：主应用三窗口见 `docs/design/desktop-main-shell-design.md`  
> 形态：**方案 2** — 悬浮球只负责打开聊天；聊天为独立窗口，互不绑定

## 1. 目标

桌面始终置顶悬浮球；单击打开（或聚焦）独立聊天窗。球与聊天**可分别拖动**；关闭聊天后球仍在。聊天窗同样始终置顶（更接近豆包）。

## 2. 已确认决策

| 项 | 选择 |
|----|------|
| 形态 | **双窗口**：球窗 + 聊天窗（废弃「单窗展开面板」） |
| 球职责 | 仅开关/聚焦聊天，不承载聊天 UI |
| 置顶 | 球与聊天窗均 `alwaysOnTop` |
| 贴边 | 仅球：松手吸左右边并**半隐藏**；打开聊天后自动半藏 |
| 打开方式 | 单击球；已打开则 `show` + `setFocus` |
| 关闭聊天 | 关聊天窗；球保留；再点球重新打开/聚焦 |
| 聊天能力 | 复用现有 `App` 聊天页 |

## 3. 交互

### 3.1 球窗（label: `main`）

- 48×48 透明无边框置顶圆球（`avatar-bot.png`）
- 可拖；5px 阈值区分单击与拖动
- 松手吸附最近左右工作区边缘
- 离线红点 / 忙碌脉冲（可选探活）

### 3.2 聊天窗（label: `chat`）

- 约 400×640，始终置顶；**透明无边框**（`transparent` + `decorations: false`）
- 视觉：无整窗白底，仅消息气泡 + 胶囊输入条 + 轻量顶栏浮在桌面上（类 Eney）
- 可独立拖动（顶栏 `data-tauri-drag-region`）；右上角 ✕ 关闭
- 首次点击创建；之后若仍存在则显示并聚焦，并重新贴到球旁
- 用户点关闭后窗口销毁；再点球重新创建（会话靠 `localStorage` 的 sessionId 保持）

### 3.3 浏览器调试

非 Tauri 环境直接渲染全页 `App`（不显示球）。

## 4. 技术

- Tauri 2：`WebviewWindow` 创建/获取 `chat` 窗
- `main.tsx` 按 `getCurrentWindow().label` 分支：`main` → 球壳；`chat` → `App`
- capabilities：`main` + `chat`；含 `create-webview-window`、`show`、`set-focus`、`unminimize` 等
- 后端无改动

## 5. 第一期不做

- 贴边半隐藏、系统托盘、开机自启、全局快捷键
- 关闭聊天时改为 hide 复用（可后续优化启动速度）

## 6. 验收

1. 启动只有置顶小球  
2. 点球打开独立聊天窗；球仍在且可单独拖  
3. 聊天窗可单独拖、也置顶  
4. 关聊天后球还在；再点球能再开  
5. 聊天功能与现网一致  
