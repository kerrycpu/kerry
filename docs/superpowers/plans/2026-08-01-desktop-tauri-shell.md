# Desktop Tauri Shell Implementation Plan

> **For agentic workers:** Execute task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** 用 Tauri 把现有 `desktop-app` 聊页变成 Windows 桌面窗口；后端仍手动启动。

**Architecture:** 在 `desktop-app` 增加 `src-tauri`；开发时 Vite 跑前端，Tauri 开窗口；API 直连 `http://127.0.0.1:8080`。

**Tech Stack:** Tauri 2, Vite 6, React 19, Rust

**Design:** `docs/design/desktop-tauri-shell-design.md`

## Global Constraints

- 不自动启停 Java
- 不做语音/文件/安装包
- 复用现有聊天 UI

---

### Task 1: 安装 Rust（本机缺 cargo）

- [ ] 安装 rustup（默认 toolchain）
- [ ] 新开终端验证 `cargo --version`

### Task 2: 接入 Tauri 到 desktop-app

- [ ] 安装 `@tauri-apps/cli` / `@tauri-apps/api`
- [ ] 生成或手写 `src-tauri`（app 名 306-agent-desktop）
- [ ] `package.json` 增加 `tauri:dev` / `tauri:build`
- [ ] Vite：`clearScreen: false`，固定 port 5173，`strictPort: true`
- [ ] 前端：非空 `VITE_API_BASE_URL` 默认 `http://127.0.0.1:8080`（Tauri 窗口无 Vite 代理）
- [ ] 后端连不上时错误文案更友好

### Task 3: 文档 + 验收

- [ ] 更新 `desktop-app/README.md`
- [ ] `npm run tauri:dev` 能开窗口
- [ ] 后端开着时能流式聊天

---
