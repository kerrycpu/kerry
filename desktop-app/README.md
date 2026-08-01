# 306 Agent 桌面聊天

对接后端 `POST /api/desktop/chat/stream`，支持浏览器与 Tauri 桌面窗口。

## 方式一：浏览器开发页

1. 启动后端（默认 `8080`）：

```powershell
cd D:\xly\306-token
mvn spring-boot:run
```

2. 启动前端：

```powershell
cd D:\xly\306-token\desktop-app
npm install
npm run dev
```

3. 打开 http://localhost:5173 。

## 方式二：桌面窗口（Tauri）

需已安装 Rust（`cargo --version` 可用）。

```powershell
cd D:\xly\306-token\desktop-app
npm run tauri:dev
```

会弹出独立窗口；请先确保后端已启动，否则聊天会提示连不上。

可选：设置 `VITE_API_BASE_URL=http://127.0.0.1:8080`。
