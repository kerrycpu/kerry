# Kora 桌面聊天

对接后端 `POST /api/desktop/chat/stream`，支持浏览器与 Tauri 桌面窗口。

Tauri 形态为**三窗口 + 双启动入口**：始终置顶悬浮球（`main`）负责打开快捷聊天浮层（`chat`）；主应用（`home`）为 ChatGPT Classic 式界面（左侧历史 + 右侧对话），由 `--home` 启动或从浮层 ↗ 打开。三窗可独立拖动/关闭/聚焦，球始终保留。

设计说明：[`docs/design/desktop-main-shell-design.md`](../docs/design/desktop-main-shell-design.md)（主界面）；[`docs/design/desktop-floating-ball-design.md`](../docs/design/desktop-floating-ball-design.md)（悬浮球）；[`docs/design/desktop-wechat-bind-design.md`](../docs/design/desktop-wechat-bind-design.md)（微信扫码绑定）；[`docs/design/desktop-user-profile-design.md`](../docs/design/desktop-user-profile-design.md)（个人资料）。

品牌图标：替换线稿后运行 `python scripts/gen-brand-icons.py`，再执行 `npx tauri icon src-tauri/icons/app-icon-source.png` 刷新安装包/任务栏图标；悬浮球使用 `src/assets/avatar-bot.png`。

## 微信扫码绑定（必须先登录再聊）

桌面端须绑定微信 ClawBot 用户后才能聊天；未绑定时主界面与快捷聊天窗均显示绑定页。

### 1. 配置手机可访问的后端地址

在 `claw-app/src/main/resources/application-local.properties`（已 gitignore）设置：

```properties
desktop.bind.public-base-url=http://192.168.x.x:8080
```

把 `REPLACE_WITH_LAN_IP` 或 `192.168.x.x` 换成 `ipconfig` 查到的本机 IPv4（**勿用 `localhost`**）。改完重启后端；防火墙放行 `8080`。

### 2. 启动后端与桌面主应用

```powershell
# 终端 1：后端（多模块）
cd D:\xly\306-token
mvn -pl claw-app -am spring-boot:run

# 终端 2：球 + 主界面
cd D:\xly\306-token\desktop-app
npm run tauri:dev:home
```

### 3. 扫码并完成绑定

1. 主界面出现绑定二维码与状态文案。  
2. 手机微信扫码 → 打开说明页（可复制口令）。  
3. 在微信对 **ClawBot** 发送：`绑定 xxxxxxxx`（口令与二维码旁提示一致）。  
4. 桌面轮询成功后显示已登录，可开始聊天；`desktopToken` 保存在 **localStorage**，重启仍保持登录。

快捷聊天窗（浮层）未绑定时同样走绑定页；任一窗口完成绑定后全局生效。

### 4. 个人资料与退出绑定

点击左侧栏底部用户区，进入个人资料页：可改**显示名**与**头像**（按微信绑定账号存后端）。侧栏、主窗与浮窗聊天气泡共用。资料页底部可 **「退出绑定」**（吊销 token；服务端资料保留）。

## 方式一：浏览器开发页

1. 启动后端（默认 `8080`）：

```powershell
cd D:\xly\306-token
mvn -pl claw-app -am spring-boot:run
```

2. 启动前端：

```powershell
cd D:\xly\306-token\desktop-app
npm install
npm run dev
```

3. 打开 http://localhost:5173 。

- **默认**：渲染主应用 `HomeShell`（左侧历史 + 右侧对话），便于调试主界面。
- **浮层调试**：http://localhost:5173/?view=chat — 渲染嵌入式快捷聊天（与 Tauri `chat` 窗一致）。

会话历史保存在浏览器 **localStorage**（与桌面端同源共享 key）。

## 方式二：桌面悬浮球（Tauri）

需已安装 Rust（`cargo --version` 可用）。后端仍用：

```powershell
cd D:\xly\306-token
mvn -pl claw-app -am spring-boot:run
```

### 入口 A：仅悬浮球

另开终端启动桌面壳（若提示找不到 cargo，先把 `D:\dev\rust\cargo\bin` 加进当前会话 Path）：

```powershell
cd D:\xly\306-token\desktop-app
npm run tauri:dev
```

预期行为：

- 启动后只有**始终置顶**的小球（约 48×48）
- **单击**球：打开独立快捷聊天窗（也置顶）；球仍在，可单独拖
- 聊天已打开时再点球：聚焦聊天窗
- **关闭**聊天窗：只关聊天，球留下；再点球可再开
- **拖动**球后松手：吸附到工作区左右边缘（不半藏）
- 快捷聊天顶栏 **↗**：打开或聚焦主应用界面（左侧可见历史）

### 入口 B：球 + 主应用

```powershell
cd D:\xly\306-token\desktop-app
npm run tauri:dev:home
```

开发脚本通过环境变量 `OPEN_HOME=1` 打开主界面（避免 `tauri dev -- --home` 被误传给 cargo）。球与主应用窗同时出现；主应用有系统标题栏、可最大化；球仍可打开快捷聊天。

打包后可用两个快捷方式：同一 exe，主应用快捷方式带 `--home`（或设置 `OPEN_HOME=1`）。

注意：修改 `src-tauri/tauri.conf.json`（或 capabilities）后，必须**重启** `npm run tauri:dev` / `tauri:dev:home`，仅靠 Vite HMR 不会生效。

请先确保后端已启动，否则聊天会提示连不上；球上可能出现离线红点。

可选：设置 `VITE_API_BASE_URL=http://127.0.0.1:8080`。

## 会话历史

- 存储：**localStorage**（key `desktop-agent-chat-history-v1`）
- 浮层与主界面**共用**同一份历史；「新聊天」与侧栏切换会话两边同步
- 从浮层 ↗ 打开主界面时，会聚焦当前正在聊的会话

## 功能

- 文字流式回复（NDJSON）
- 图片内联显示、文件下载卡片（后端 `sendImage/sendFile` 以 base64 下发）
- 🎤 语音输入：浏览器采集 16kHz PCM → `POST /api/desktop/asr` → 识别文字填入输入框；
  语音输入发出的消息会触发 bot **语音回复**（MP3 语音气泡内联播放）
- 📎 发图片/文件给 bot：选文件、截图粘贴或**拖拽文件到窗口**，可配文字；
  支持 PDF、DOCX、TXT/MD/CSV/JSON 及常见代码文件；图片走视觉模型，文件走 `file_read` 工具
- 🔊 任意文字回复可点播朗读：`POST /api/desktop/tts`
- ASR/TTS 复用后端百度语音配置（`baidu.*`），未配置时对应功能提示不可用

## 打包 MSI

```powershell
npm run tauri:build -- -- --bundles msi
```
