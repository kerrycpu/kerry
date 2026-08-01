# 306 Agent 桌面聊天（Phase B）

浏览器版聊天页，对接后端 `POST /api/desktop/chat/stream`。

## 运行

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

3. 打开 http://localhost:5173 ，输入消息即可看到流式回复。

可选：设置 `VITE_API_BASE_URL=http://127.0.0.1:8080`（不设置时走 Vite 代理）。
