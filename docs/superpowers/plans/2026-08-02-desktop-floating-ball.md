# 桌面悬浮球 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将现有桌面聊天窗改成始终置顶的悬浮球：单击展开聊天面板，再点/Esc 收起，松手贴左右边。

**Architecture:** 单 Tauri 透明无边框窗口；前端维护 `collapsed | expanded`，切换时改窗口 size/position；聊天 UI 完整复用现有 `App` 内容区。贴边与展开方向用纯函数计算（可单测），窗口 API 只在壳层调用。

**Tech Stack:** Tauri 2.11 + `@tauri-apps/api` 2.x、React 19、Vite 6。后端无改动。

## Global Constraints

- 遵循 `docs/design/desktop-floating-ball-design.md` 已确认决策
- 球约 64×64；展开约 380×560；始终置顶；贴边不半藏
- 单击切换 / Esc 收起；拖动阈值 5px
- 保留 `dragDropEnabled: false`（面板内 HTML5 拖文件）
- 不新增 Java 后端接口
- **不要擅自 git commit**（除非用户明确要求）

---

## File Structure

| 文件 | 职责 |
|------|------|
| `desktop-app/src/geometry.ts` | 纯函数：贴边、展开方向、窗口矩形计算 |
| `desktop-app/src/geometry.test.ts` | 几何纯函数单测（若项目无 vitest 则用手工断言脚本，或跳过测、在 Task 内用 node 跑简易断言） |
| `desktop-app/src/FloatingShell.tsx` | 球/面板壳：模式切换、拖动阈值、Esc、调用 Tauri window API |
| `desktop-app/src/App.tsx` | 现有聊天逻辑；由 Shell 在展开态渲染（或 Shell 包裹 App） |
| `desktop-app/src/main.tsx` | 根挂载改为 `FloatingShell` |
| `desktop-app/src/index.css` | 透明根、球、面板容器；`pointer-events` |
| `desktop-app/src-tauri/tauri.conf.json` | 透明/置顶/无边框/初始 64×64 |
| `desktop-app/src-tauri/capabilities/default.json` | window 尺寸/位置/拖动/monitor 权限 |
| `docs/design/desktop-agent-design.md` | 一行进度同步 |

**依赖：** 已有 `@tauri-apps/api`；几何测试优先用 Vite 自带方式——本计划 **不强制加 vitest**，Task 1 用可独立运行的 `node --experimental-strip-types` 或把几何函数写成可被 `tsx` 跑的断言。若加 vitest 成本高则：几何函数写清 JSDoc + 手工用浏览器控制台验证坐标。

---

### Task 1: 几何纯函数（贴边 + 展开矩形）

**Files:**
- Create: `desktop-app/src/geometry.ts`
- Create: `desktop-app/scripts/check-geometry.mjs`（无测试框架时的断言脚本）

**Interfaces:**
- Produces:
  - `BALL = 64`
  - `PANEL_W = 380`, `PANEL_H = 560`
  - `snapToHorizontalEdge(x, y, ballSize, workArea: {x,y,width,height}) => { x, y }`
  - `expandedBounds(ballAnchor: {x,y}, workArea) => { x, y, width, height, panelSide: 'left'|'right' }`
  - `collapsedBounds(ballAnchor: {x,y}) => { x, y, width: 64, height: 64 }`

- [ ] **Step 1: 实现 `geometry.ts`**

```ts
export const BALL = 64;
export const PANEL_W = 380;
export const PANEL_H = 560;

export type Rect = { x: number; y: number; width: number; height: number };
export type Point = { x: number; y: number };

export function snapToHorizontalEdge(
  x: number,
  y: number,
  ballSize: number,
  work: Rect,
): Point {
  const mid = x + ballSize / 2;
  const centerX = work.x + work.width / 2;
  const snappedX = mid < centerX ? work.x : work.x + work.width - ballSize;
  const maxY = work.y + work.height - ballSize;
  const snappedY = Math.min(Math.max(y, work.y), maxY);
  return { x: snappedX, y: snappedY };
}

export function expandedBounds(anchor: Point, work: Rect): Rect & { panelSide: 'left' | 'right' } {
  const ballCenterX = anchor.x + BALL / 2;
  const workCenterX = work.x + work.width / 2;
  const panelSide = ballCenterX < workCenterX ? 'right' : 'left';
  const width = BALL + PANEL_W;
  const height = Math.max(BALL, PANEL_H);
  let x = panelSide === 'right' ? anchor.x : anchor.x + BALL - width;
  let y = anchor.y;
  // clamp into work area
  x = Math.min(Math.max(x, work.x), work.x + work.width - width);
  y = Math.min(Math.max(y, work.y), work.y + work.height - height);
  return { x, y, width, height, panelSide };
}

export function collapsedBounds(anchor: Point): Rect {
  return { x: anchor.x, y: anchor.y, width: BALL, height: BALL };
}
```

- [ ] **Step 2: 写断言脚本并跑通**

`desktop-app/scripts/check-geometry.mjs`：动态 import 编译后或内联复制关键断言——更简单：用 Vite 的 `npx tsx` 若可用；否则把关键断言写进脚本并 `node` 跑（把函数复制进 mjs 仅用于校验，**以 `geometry.ts` 为准**）。

最小断言：
- work `{0,0,1920,1080}`，球在左侧 → snap x=0
- 球在右侧 → snap x=1920-64
- 左半展开 → `panelSide==='right'`，width=64+380

Run: `node desktop-app/scripts/check-geometry.mjs`  
Expected: 打印 `geometry ok`，exit 0

---

### Task 2: Tauri 窗口配置 + capabilities

**Files:**
- Modify: `desktop-app/src-tauri/tauri.conf.json`
- Modify: `desktop-app/src-tauri/capabilities/default.json`

**Interfaces:**
- Produces: 启动即为透明置顶 64×64 窗；前端有权改 size/position/拖动/读 monitor

- [ ] **Step 1: 改 `tauri.conf.json` 的 window**

```json
{
  "title": "306 Agent",
  "width": 64,
  "height": 64,
  "resizable": false,
  "fullscreen": false,
  "decorations": false,
  "transparent": true,
  "alwaysOnTop": true,
  "skipTaskbar": true,
  "dragDropEnabled": false
}
```

- [ ] **Step 2: 扩展 `capabilities/default.json` permissions**

在 `core:default` 之外增加（Tauri 2 权限标识）：

```json
"core:window:allow-set-size",
"core:window:allow-set-position",
"core:window:allow-outer-position",
"core:window:allow-outer-size",
"core:window:allow-start-dragging",
"core:window:allow-current-monitor",
"core:window:allow-primary-monitor",
"core:window:allow-scale-factor"
```

若启动时报权限名不对，以 `desktop-app/src-tauri/gen/schemas` 里实际名为准微调。

- [ ] **Step 3: 手动冒烟**

Run: `cd desktop-app && npm run tauri:dev`  
Expected: 出现无边框小窗（可能仍是白块，UI 下一 Task 再圆）；改 conf 后必须重启，不是 HMR。

---

### Task 3: FloatingShell + 透明样式 + 接线

**Files:**
- Create: `desktop-app/src/FloatingShell.tsx`
- Modify: `desktop-app/src/main.tsx`
- Modify: `desktop-app/src/index.css`
- Modify: `desktop-app/src/App.tsx`（必要时：去掉外层 `100vh` 占满，改为填满面板；浏览器非 Tauri 时仍可全页调试）

**Interfaces:**
- Consumes: `geometry.ts` 全部导出；`@tauri-apps/api/window` 的 `getCurrentWindow`；`@tauri-apps/api/dpi` 的 `LogicalSize` / `LogicalPosition`（以实际 API 为准）
- Produces: 收起只显示球；展开显示球+聊天；非 Tauri（纯浏览器）降级为始终展开全页，方便调试

- [ ] **Step 1: 实现 `FloatingShell.tsx` 骨架**

要点：
- `const isTauri = '__TAURI_INTERNALS__' in window`
- state: `expanded: boolean`，`panelSide: 'left'|'right'`
- `toggle`：读当前 outer position 作为 anchor → `expandedBounds` / `collapsedBounds` → `setSize` + `setPosition`
- 球上 `onPointerDown`：记录起点；`onPointerUp`：若位移 &lt; 5 则 `toggle`，否则在拖结束时（`onDragEnd`/`mouseup`）读位置并 `snapToHorizontalEdge` 后 `setPosition`
- 拖动：Tauri 下球区域 `getCurrentWindow().startDragging()`；拖完用轮询或 `moved` 事件拿位置再 snap（若 API 无 drag-end，则在 pointerup 且曾拖动时 `outerPosition()` + snap）
- Esc：`useEffect` 监听 keydown → `expanded && collapse()`
- 展开时渲染 `<div className="panel">` 内嵌现有聊天（把 `App` 默认导出的聊天内容提出，或直接 `<App embedded />`）

推荐对 `App` 的最小改动：增加可选 prop：

```tsx
export default function App({ embedded = false }: { embedded?: boolean }) {
  // embedded 时不要 min-height:100vh 的欢迎页撑满屏幕，用 height:100%
}
```

或 `FloatingShell` 直接 import 并渲染现有 `App`，用 CSS 把 `.app` 限制在 `.panel` 内。

- [ ] **Step 2: CSS**

```css
html, body, #root {
  background: transparent;
  margin: 0;
  overflow: hidden;
}
.shell {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: flex-start;
  pointer-events: none; /* 透明区不点穿：子元素再打开 */
}
.shell .ball,
.shell .panel {
  pointer-events: auto;
}
.ball {
  width: 64px;
  height: 64px;
  border-radius: 50%;
  overflow: hidden;
  box-shadow: 0 4px 16px rgba(0,0,0,.25);
  cursor: grab;
  flex-shrink: 0;
}
.ball img { width: 100%; height: 100%; object-fit: cover; }
.ball.busy { animation: micPulse 1.2s infinite; } /* 复用已有脉冲或新建 */
.ball .dot-offline {
  position: absolute; right: 4px; bottom: 4px;
  width: 10px; height: 10px; border-radius: 50%; background: #e53935;
}
.panel {
  width: 380px;
  height: 560px;
  border-radius: 16px;
  overflow: hidden;
  background: #fff;
  box-shadow: 0 8px 32px rgba(0,0,0,.18);
}
.shell.side-left { flex-direction: row-reverse; } /* 面板在左、球在右 */
.shell.side-right { flex-direction: row; }
```

- [ ] **Step 3: `main.tsx` 挂载 Shell**

```tsx
import FloatingShell from './FloatingShell';
createRoot(document.getElementById('root')!).render(<FloatingShell />);
```

- [ ] **Step 4: 构建检查**

Run: `cd desktop-app && npm run build`  
Expected: exit 0

- [ ] **Step 5: `tauri:dev` 验收（对照设计文档 §8）**

1. 启动见置顶小球  
2. 单击展开 / 再点或 Esc 收起  
3. 拖到左右边松手吸边  
4. 展开后聊天可用（需后端）  
5. 后端未启动时有红点（探活：`GET` 或对 `/api/desktop/chat/stream` 的轻量 HEAD/失败计数；可用现有 Failed to fetch 逻辑设 `offline`）

---

### Task 4: 文档同步 + README

**Files:**
- Modify: `docs/design/desktop-agent-design.md`（状态一行）
- Modify: `desktop-app/README.md`（悬浮球说明、需重启 tauri:dev）

- [ ] **Step 1: 更新设计状态与 README 启动说明**
- [ ] **Step 2: 对照 `desktop-floating-ball-design.md` §8 勾验收**

---

## Spec coverage check

| 设计要求 | Task |
|----------|------|
| 单窗球↔面板 | Task 3 |
| alwaysOnTop / 透明 / 无边框 | Task 2 |
| 贴边不半藏 | Task 1 + 3 |
| 单击 / Esc | Task 3 |
| 展开方向按左右半屏 | Task 1 + 3 |
| 复用聊天能力 | Task 3 内嵌 App |
| 离线红点 / 忙碌脉冲 | Task 3 |
| 不做半藏/托盘/自启 | 无对应 Task（刻意） |

## Placeholder scan

无 TBD；权限名若与 gen schema 不符则在 Task 2 Step 2 按实际名修正（已写明）。
