# 桌面端接入方案说明

> 来源：产品/方案说明（Tauri + React + Spring Boot）  
> 落地仓库：`306-token`（与微信 iLink 共用同一套 Agent）  
> 状态：**Phase B 已落地**（浏览器/桌面 NDJSON；2026-08-03 起 LLM 走 SSE 真流式 delta）；**Tauri 桌面窗口已跑通**（dev + MSI 打包）；
> **媒体/语音已补全**（图片/文件/语音输入/TTS，见 `docs/design/desktop-media-voice-design.md`）；
> **悬浮球已落地**（置顶球 ↔ 展开聊天面板，见 `docs/design/desktop-floating-ball-design.md`）  
> Phase B 计划：`docs/superpowers/plans/2026-08-01-desktop-agent-phase-b.md`  
> 桌面窗口设计：`docs/design/desktop-tauri-shell-design.md`  
> 悬浮球设计：`docs/design/desktop-floating-ball-design.md`

---

## 0. 先做多少？（大白话）

后面开发可以分三档，按精力选一档当「第一期」：

| 档位 | 一句话 | 大概做什么 |
|------|--------|------------|
| **A：能聊就行** | 电脑上能打字问、拿完整回答 | 后端提供桌面聊天接口；界面可以后做，或先用浏览器试 |
| **B：边想边出字** ✅ **当前第一期** | 像 ChatGPT 一样一个字一个字冒出来 | 在 A 的基础上加流式返回（NDJSON） |
| **C：文档里那套尽量都上** | 文字流式 + 语音通话 + 传文件/下文件 | 按本文第 3～4 节完整做 |

**Phase B 范围：** `POST /api/desktop/chat/stream` + 浏览器 Vite 聊天页；**不做**语音 WS、文件、Tauri。  
语音和文件放到 Phase C，避免和微信侧未测功能缠在一起。

**分支建议**：从 `feature/skill-workflow` 再开 `feature/desktop-agent`，做完合回 skill-workflow，测稳再进 `kerry`。

**本仓库路径对照**（原文若写 openclaw，以这里为准）：

- 后端根目录：`D:\xly\306-token`
- 桌面壳（规划）：`D:\xly\306-token\desktop-app`
- 与微信关系：只新增桌面接入层，**复用** `AgentDispatcher` / Handler / Skill / Tool / Memory

---

## 1. 方案总览

当前项目的桌面端采用 `Tauri + React + Spring Boot` 的组合。

- `desktop-app` 负责桌面壳、界面和本地文件能力
- Java 后端负责 agent 编排、会话、文件、语音和工具调用

这套方案的核心思路是：桌面端只做交互和本地能力，真正的智能能力和业务编排都放在后端统一处理。

## 2. 为什么用这套方案

- 复用现有 Web 技术栈，开发速度快
- Tauri 比 Electron 更轻，适合做本地桌面壳
- Java 后端便于统一管理 agent、RAG、语音、文件、工具链
- 通过 HTTP、NDJSON 流和 WebSocket 分层通信，前端体验更接近实时
- 本地保存、下载、文档导出等能力可以交给 Tauri 原生命令处理

## 3. 桌面端怎么工作

### 3.1 前端

`desktop-app` 是一个 React + Vite 应用，Tauri 负责把它包成桌面程序。

### 3.2 后端

Spring Boot 提供桌面专用接口：

- `/api/desktop/overview`
- `/api/desktop/conversations`
- `/api/desktop/chat`
- `/api/desktop/chat/stream`
- `/api/desktop/audio/transcribe`
- `/api/desktop/files/upload`
- `/api/desktop/files/generated/{fileId}`
- `/api/desktop/documents/*`

### 3.3 交互方式

- 普通聊天：HTTP `POST` + `NDJSON` 流式返回
- 语音通话：WebSocket 长连接
- 文件保存：Tauri 本地命令

## 4. Agent 和桌面端怎么交互

### 4.1 文本聊天

桌面端调用 `/api/desktop/chat/stream`，后端边推理边返回：

- `status`：当前阶段（`thinking` / 工具进度等；前端可并入「思考过程」面板）
- `thinking`：模型推理增量（`reasoning_content` 等；需支持思考的模型，如 `deepseek-reasoner` 或开启 `llm.text.enable-thinking`）
- `delta`：正文增量（前端打字机节流上屏）
- `done`：最终结果
- `error`：异常信息

### 4.2 语音通话

桌面端通过 WebSocket 连接：

`ws://127.0.0.1:8080/api/desktop/voice-call/ws`

客户端会发送：

- `start`
- `audio_chunk`
- `interrupt`
- `stop`
- `ping`

服务端会回：

- `status`
- `transcript_final`
- `delta`
- `voice_chunk`
- `done`

### 4.3 文件和文档

- 上传文件后，后端提取内容并做会话级 RAG
- 生成文件后，前端通过文件下载接口获取
- 下载/导出时，Tauri 负责把内容保存到本机

## 5. 需要什么环境

- Node.js 18+，带 `npm`
- Rust 1.77.2+，带 `cargo`
- Windows WebView2 Runtime
- Microsoft Visual C++ Build Tools

## 6. 怎么安装

Windows 下建议按这个顺序装：

1. 先安装 Node.js LTS
2. 再安装 Rust，确认 `cargo --version`

## 7. 怎么运行

### 7.1 后端

```powershell
cd D:\xly\306-token
# 或使用项目惯用启动方式，例如：
mvn spring-boot:run
```

默认端口是 `8080`（以 `application.properties` 为准）。

### 7.2 桌面端

```powershell
cd D:\xly\306-token\desktop-app
npm install
npm run tauri:dev
```

桌面端开发服务默认跑在 `5173`，Tauri 会打开桌面窗口。

## 8. 连接方式

- 前端默认访问后端：`http://127.0.0.1:8080`
- 桌面端通过 `VITE_API_BASE_URL` 可改后端地址
- 后端放行了 `tauri://localhost`、`http://tauri.localhost`、`http://localhost:*`、`http://127.0.0.1:*`

## 9. 本地保存

Tauri 暴露了两个本地命令：

- `save_download_file`
- `save_document_file`

它们会把生成文件写入下载目录或桌面目录，并自动避免重名覆盖。

---

## 10. 和微信 iLink 的边界（本仓库补充）

| | 微信 | 桌面 |
|--|------|------|
| 接入包 | `ilink/` | 规划：`desktop/` 或 `controller` 下 `/api/desktop/**` |
| 回复 | `IlinkReplySender` | 规划：桌面侧 HTTP/WS 推送（可另实现 `ReplySender`） |
| Agent 核心 | 共用 | 共用 |

原则：**桌面端只做「收消息 / 回消息 / 本地存文件」**，业务编排不在前端重复实现。
